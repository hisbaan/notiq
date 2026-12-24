"""Loopback HTTP/WebSocket adapter for the single-user Blood mailbox."""
import asyncio
import hmac
import os
from pathlib import Path
import re

from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed

TOKEN = re.compile(r"[0-9a-f]{64}")


class Transport:
    def __init__(self, mailbox, reader):
        self.mailbox = mailbox
        self.reader = reader
        self.publisher = None
        self.generation = 0
        self.lock = asyncio.Lock()

    async def call(self, command):
        async with self.lock:
            self.mailbox.stdin.write((command + "\n").encode())
            await self.mailbox.stdin.drain()
            line = await self.mailbox.stdout.readline()
            if not line:
                raise RuntimeError("mailbox stopped")
            return line.decode().strip()

    async def post(self, reader, writer):
        status = "400 Bad Request"
        try:
            async with asyncio.timeout(4):
                headers = (await reader.readuntil(b"\r\n\r\n")).decode("ascii").split("\r\n")
                if headers[0] != "POST /v1/code HTTP/1.1":
                    raise ValueError()
                fields = {k.lower(): v.strip() for k, v in
                          (line.split(":", 1) for line in headers[1:] if line)}
                size = int(fields.get("content-length", "0"))
                if not 1 <= size <= 512 or "transfer-encoding" in fields:
                    raise ValueError()
                body = (await reader.readexactly(size)).decode("ascii")
                if not re.fullmatch(r"[A-Za-z0-9_-]+", body):
                    raise ValueError()
                if not self.publisher or not hmac.compare_digest(
                        fields.get("authorization", ""), "Bearer " + self.publisher):
                    status = "403 Forbidden"
                else:
                    result = await self.call("post " + body)
                    status = "204 No Content" if result == "ok" else "429 Too Many Requests"
        except (ValueError, TimeoutError, asyncio.IncompleteReadError, asyncio.LimitOverrunError):
            pass
        finally:
            writer.write(f"HTTP/1.1 {status}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".encode())
            writer.close()

    async def subscribe(self, ws):
        try:
            await self.stream(ws)
        except (ConnectionClosed, TimeoutError):
            return

    async def stream(self, ws):
        if not hmac.compare_digest(ws.request.headers.get("Authorization", "").encode(),
                                   ("Bearer " + self.reader).encode()):
            return await ws.close(1008)
        token = await asyncio.wait_for(ws.recv(), 5)
        if not isinstance(token, str) or not TOKEN.fullmatch(token):
            return await ws.close(1008)
        self.generation += 1
        generation = self.generation
        if token != self.publisher:
            self.publisher = None
            await self.call("clear")
            self.publisher = token
        await ws.send("ready")
        while self.generation == generation:
            item = await self.call("get")
            if item == "empty":
                try:
                    await asyncio.wait_for(ws.wait_closed(), .4)
                    return
                except TimeoutError:
                    continue
            await ws.send(item)
            if await asyncio.wait_for(ws.recv(), 10) != "ack":
                return
            await self.call("ack " + item)


async def main():
    token = os.environ.pop("NOTIQ_READER")
    if not TOKEN.fullmatch(token):
        raise ValueError("Expected a 32-byte lowercase hex reader token")
    child = await asyncio.create_subprocess_exec(Path(__file__).with_name("mailbox"),
        stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE)
    bridge = Transport(child, token)
    http = await asyncio.start_server(bridge.post, "127.0.0.1", 8711, limit=4096)
    async with http, serve(bridge.subscribe, "127.0.0.1", 8712, max_size=1024):
        # Expire ciphertext even when the subscriber is offline.
        while child.returncode is None:
            await asyncio.sleep(1)
            await bridge.call("get")
        raise RuntimeError("mailbox stopped")


if __name__ == "__main__":
    asyncio.run(main())
