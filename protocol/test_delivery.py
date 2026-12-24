"""Run from repository root after building both Blood binaries."""
import asyncio
import os
from pathlib import Path
import sys
import time
import unittest

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from websockets.asyncio.client import connect
from websockets.asyncio.server import serve
from websockets.exceptions import ConnectionClosed

ROOT = Path(__file__).resolve().parents[1]
sys.path.extend([str(ROOT / "desktop"), str(ROOT / "relay")])
from bridge import Desktop, encode, open_frame
from transport import Transport


class Delivery(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.engine = Desktop()
        self.proc = await asyncio.create_subprocess_exec(ROOT / "relay/mailbox",
            stdin=asyncio.subprocess.PIPE, stdout=asyncio.subprocess.PIPE)
        self.transport = Transport(self.proc, "a" * 64)
        self.http = await asyncio.start_server(self.transport.post, "127.0.0.1", 0)
        self.ws = await serve(self.transport.subscribe, "127.0.0.1", 0)

    async def asyncTearDown(self):
        self.http.close()
        self.ws.close()
        await self.ws.wait_closed()
        self.proc.terminate()
        await self.proc.wait()
        self.engine.engine.stdin.close()
        self.engine.engine.stdout.close()
        self.engine.engine.wait()

    async def client(self, token="a", publisher="b"):
        ws = await connect(f"ws://127.0.0.1:{self.ws.sockets[0].getsockname()[1]}",
                           additional_headers={"Authorization": "Bearer " + token * 64}, proxy=None)
        await ws.send(publisher * 64)
        self.assertEqual(await ws.recv(), "ready")
        return ws

    async def post(self, body, token="b"):
        r, w = await asyncio.open_connection("127.0.0.1", self.http.sockets[0].getsockname()[1])
        w.write((f"POST /v1/code HTTP/1.1\r\nAuthorization: Bearer {token * 64}\r\n"
                 f"Content-Length: {len(body)}\r\n\r\n{body}").encode())
        reply = await r.read()
        w.close()
        return int(reply.split()[1])

    def test_android_fixture(self):
        body = (ROOT / "protocol/vector.txt").read_text().strip()
        self.assertEqual(open_frame(encode(bytes(range(32))), body), "receive 1700000000000 012345")

    async def test_delivery(self):
        key = bytes(range(32))
        message = f"receive {int(time.time()*1000)} 012345"
        iv = os.urandom(12)
        body = encode(iv + AESGCM(key).encrypt(iv, message.encode(), None))
        with self.assertRaises(InvalidTag):
            open_frame(encode(bytes(32)), body)
        with self.assertRaises(ConnectionClosed):
            await self.client("c")
        ws = await self.client()
        await ws.close()
        self.assertEqual(await self.post(body, "d"), 403)
        self.assertEqual(await self.post(body), 204)
        self.assertEqual(await self.post(body), 204)
        self.assertEqual(await self.post("different"), 429)
        ws = await self.client()
        received = await asyncio.wait_for(ws.recv(), 2)
        self.assertEqual(self.engine.call(open_frame(encode(key), received)), "notify")
        await ws.send("ack")
        self.assertEqual(self.engine.call("focus 8"), "pending")
        self.assertEqual(self.engine.call("fill 8"), "insert 012345")
        self.assertEqual(self.engine.call("fill 8"), "idle")
        await ws.close()
        ws = await self.client(publisher="e")
        self.assertEqual(await self.post(body), 403)
        self.assertEqual(await self.transport.call("get"), "empty")
        await ws.close()


if __name__ == "__main__":
    unittest.main()
