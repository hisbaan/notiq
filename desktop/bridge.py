"""System interfaces for the Blood CLI and offer engine."""
import asyncio
import base64
import fcntl
import getpass
import hashlib
import json
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import time

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from websockets.asyncio.client import connect
from websockets.exceptions import WebSocketException

HERE = Path(__file__).resolve().parent
STATE = Path.home() / ".local/state/notiq"
SOCKET = STATE / "control"
MAC = sys.platform == "darwin"


def vault():
    if MAC:
        from keyring.backends.macOS import Keyring
    else:
        from keyring.backends.SecretService import Keyring
    return Keyring()


def encode(raw):
    return base64.urlsafe_b64encode(raw).decode().rstrip("=")


def decode(value):
    raw = base64.urlsafe_b64decode(value + "=" * (-len(value) % 4))
    if encode(raw) != value:
        raise ValueError()
    return raw


def open_frame(key, frame):
    raw = decode(frame)
    return AESGCM(decode(key)).decrypt(raw[:12], raw[12:], None).decode("ascii")


async def subscribe(host, reader, publisher):
    ws = await connect(f"wss://{host}/v1/receive", additional_headers={
        "Authorization": "Bearer " + reader}, max_size=1024, proxy=None)
    try:
        await ws.send(publisher)
        if await asyncio.wait_for(ws.recv(), 5) != "ready":
            raise ValueError("Relay registration failed")
    except BaseException:
        await ws.close()
        raise
    return ws


async def pair():
    store = vault()
    if store.get_password("notiq", "desktop"):
        sys.exit("Unpair the existing phone first.")
    with open("/dev/tty", "r") as tty:
        print("Relay hostname (without https://): ", end="", flush=True)
        host = tty.readline().strip()
    reader = getpass.getpass("Relay reader token: ")
    if not re.fullmatch(r"[A-Za-z0-9.-]+(:[0-9]{1,5})?", host) or not re.fullmatch("[a-f0-9]{64}", reader):
        sys.exit("Invalid host or token")
    publisher = secrets.token_hex(32)
    bootstrap = encode(secrets.token_bytes(32))
    ws = await subscribe(host, reader, publisher)
    try:
        expiry = int(time.time() * 1000) + 120000
        data = f"notiq1 {host} {publisher} {bootstrap} {expiry}"
        print("\033[?1049h", end="", flush=True)
        print(f"Scan only on your phone. Confirm relay {host}. QR expires in two minutes.", flush=True)
        subprocess.run(["qrencode", "-t", "UTF8"], input=data.encode(), check=True)
        async with asyncio.timeout(120):
            while True:
                frame = await ws.recv()
                try:
                    kind, key = open_frame(bootstrap, frame).split()
                    if kind == "pair" and len(decode(key)) == 32:
                        break
                except (InvalidTag, ValueError):
                    pass
                await ws.send("ack")
        store.set_password("notiq", "desktop", json.dumps([host, reader, publisher, key]))
        await ws.send("ack")
    finally:
        print("\033[?1049l", end="", flush=True)
        await ws.close()
    print("Paired. Start notiq daemon.")


class Desktop:
    def __init__(self):
        self.engine = subprocess.Popen([HERE / "notiq", "engine"], stdin=subprocess.PIPE,
                                       stdout=subprocess.PIPE, text=True)
        self.online = False
        self.native = None
        self.target = None
        self.stop = asyncio.Event()

    def call(self, command):
        self.engine.stdin.write(command + "\n")
        self.engine.stdin.flush()
        reply = self.engine.stdout.readline().strip()
        if not reply:
            raise SystemExit("Blood engine stopped")
        return reply

    def hide(self):
        if self.native:
            try:
                self.native.terminate()
            except ProcessLookupError:
                pass
            self.native = None
        self.target = None

    def fill(self, target):
        if target and self.native and self.native.returncode is None and target == self.target:
            result = self.call("fill " + target)
            if result.startswith("insert "):
                self.native.stdin.write((f"insert {target} " + result.split()[1] + "\n").encode())
                self.native = None
                self.target = None
                return "requested"
        return "No active offer"

    async def watch(self):
        proc = await asyncio.create_subprocess_exec(sys.executable, HERE / "native.py",
            stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE)
        if self.call("status") != "pending":
            proc.terminate()
            await proc.wait()
            return
        self.native = proc
        while self.native is proc:
            line = (await proc.stdout.readline()).decode().strip()
            if self.native is not proc:
                break
            if not line or line == "reset":
                self.call("reset")
                self.hide()
                break
            if line == "blur":
                self.target = None
                self.call("blur")
            elif re.fullmatch("focus [0-9]+", line):
                self.target = line.split()[1]
                self.call(line)
            elif line.startswith("fill "):
                self.fill(line[5:])
        await proc.wait()

    async def control(self, reader, writer):
        try:
            cmd = (await asyncio.wait_for(reader.readline(), 2)).decode().strip()
            if cmd == "status":
                result = ("online " if self.online else "offline ") + self.call("status")
            elif cmd == "fill":
                result = self.fill(self.target)
            elif cmd in ("pause", "resume", "stop"):
                self.hide()
                result = self.call("pause" if cmd == "stop" else cmd)
                if cmd == "stop":
                    self.stop.set()
            else:
                result = "unsupported"
            writer.write((result + "\n").encode())
            await writer.drain()
        finally:
            writer.close()

    async def receive(self, config):
        host, reader, publisher, key = config
        # Persist only digests of ciphertext. Reject duplicates across restarts.
        path = STATE / "seen"
        seen = json.loads(path.read_text()) if path.exists() else {}
        while True:
            ws = None
            try:
                ws = await subscribe(host, reader, publisher)
                self.online = True
                async for frame in ws:
                    try:
                        message = open_frame(key, frame)
                        if not re.fullmatch(r"receive [0-9]{13} [0-9]{4,10}", message):
                            raise ValueError()
                        digest = hashlib.sha256(frame.encode()).hexdigest()
                        now = time.time()
                        seen = {k: v for k, v in seen.items() if v > now}
                        if digest not in seen:
                            seen[digest] = now + 180
                            tmp = path.with_suffix(".tmp")
                            tmp.write_text(json.dumps(seen))
                            tmp.replace(path)
                            result = self.call(message)
                            if result == "notify":
                                cmd = (["osascript", "-e", 'display notification "Verification code available" with title "Notiq"']
                                       if MAC else ["notify-send", "Notiq", "Verification code available"])
                                try:
                                    subprocess.run(cmd, timeout=3, check=False)
                                except (OSError, subprocess.TimeoutExpired):
                                    print("Notification unavailable", file=sys.stderr)
                                asyncio.create_task(self.watch())
                            elif result == "ambiguous":
                                self.hide()
                    except (InvalidTag, ValueError):
                        pass
                    await ws.send("ack")
            except (OSError, WebSocketException, TimeoutError):
                pass
            finally:
                self.online = False
                if ws is not None:
                    await ws.close()
            await asyncio.sleep(3)

    async def run(self, config):
        async with await asyncio.start_unix_server(self.control, path=SOCKET, limit=64):
            receiver = asyncio.create_task(self.receive(config))
            try:
                previous = time.time()
                while not self.stop.is_set():
                    if receiver.done():
                        receiver.result()
                    if abs(time.time() - previous) > 3:
                        self.call("reset")
                    previous = time.time()
                    if self.call("status") != "pending":
                        self.hide()
                    await asyncio.sleep(.25)
            finally:
                receiver.cancel()
                self.hide()
                self.engine.terminate()
                self.engine.wait()


async def main(command):
    os.umask(0o077)
    STATE.mkdir(parents=True, exist_ok=True, mode=0o700)
    STATE.chmod(0o700)
    if command in ("pair", "daemon"):
        lock = (STATE / "lock").open("w")
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        if command == "pair":
            return await pair()
        config = vault().get_password("notiq", "desktop")
        if not config:
            sys.exit("Run notiq pair first.")
        return await Desktop().run(json.loads(config))
    try:
        reader, writer = await asyncio.open_unix_connection(SOCKET)
        writer.write(("stop" if command == "unpair" else command).encode() + b"\n")
        print((await reader.readline()).decode().strip())
        writer.close()
    except (FileNotFoundError, ConnectionRefusedError):
        if command != "unpair":
            sys.exit("Daemon is not running")
    if command == "unpair":
        store = vault()
        config = store.get_password("notiq", "desktop")
        if config:
            host, reader, _, _ = json.loads(config)
            store.delete_password("notiq", "desktop")
            try:
                ws = await subscribe(host, reader, secrets.token_hex(32))
                await ws.close()
            except (OSError, WebSocketException, TimeoutError):
                print("Removed locally. Rotate relay credentials before reuse.")


if __name__ == "__main__":
    asyncio.run(main(sys.argv[1]))
