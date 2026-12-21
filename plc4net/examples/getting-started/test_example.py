#
# Licensed to the Apache Software Foundation (ASF) under one
# or more contributor license agreements.  See the NOTICE file
# distributed with this work for additional information regarding copyright ownership.
# The ASF licenses this file to you under the Apache License, Version 2.0 (the
# "License"); you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#     https://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
# WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
# License for the specific language governing permissions and limitations
# under the License.
#

"""Hardware-free tests for the getting started example.

The tests run the built program against Modbus TCP peers on loopback
sockets: the built-in C# device (no argument) and a scripted Python peer
(connection string argument, the real-device path). The scripted peer also
fails the first read or write, covering the error exit paths.
"""

import socket
import struct
import subprocess
import threading
import unittest
from pathlib import Path

DLL = Path(__file__).parent / "bin" / "Release" / "net8.0" / "getting-started.dll"


def run_example(*args):
    return subprocess.run(
        ["dotnet", str(DLL), *args], capture_output=True, text=True,
        encoding="utf-8", errors="replace", timeout=60,
    )


class BuiltInDeviceTests(unittest.TestCase):
    """No argument: the example starts its own loopback device."""

    def test_reads_and_writes_against_the_builtin_device(self):
        result = run_example()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("coil:8", result.stdout)
        self.assertIn("on = True", result.stdout)
        self.assertIn("count = -42", result.stdout)
        self.assertIn("pi = 3.14", result.stdout)
        self.assertIn("wrote count = 17", result.stdout)
        self.assertIn("Disconnected", result.stdout)


class ScriptedPeer:
    """A one-connection Modbus TCP peer that answers the example's four
    requests and records the single write it receives."""

    def __init__(self, fail_read=False, fail_write=False):
        self.server = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self.server.bind(("127.0.0.1", 0))
        self.server.listen(1)
        self.port = self.server.getsockname()[1]
        # The values the example reads; register addresses are wire addresses
        # (tag address minus one). The driver may read a merged range, so the
        # tables answer any range, not just the single addresses.
        self.registers = {11: 0x1234, 25: 0x4048, 26: 0xF5C3}
        self.coils = {}
        self.written = {}
        self.disconnected = False
        # When set, the peer answers the first read / write with a Modbus
        # exception (illegal data address) so the example takes its
        # read-failure / write-failure exit path.
        self.fail_read = fail_read
        self.fail_write = fail_write
        self._thread = threading.Thread(target=self._serve, daemon=True)
        self._thread.start()

    def _serve(self):
        try:
            with self.server.accept()[0] as conn:
                conn.settimeout(30)
                while True:
                    header = self._recv_exact(conn, 7)
                    if not header:
                        # Empty read: the client closed the connection (EOF).
                        self.disconnected = True
                        return
                    length = struct.unpack(">H", header[4:6])[0]
                    pdu = self._recv_exact(conn, length - 1)
                    response = self._respond(pdu)
                    frame = header[:2] + b"\x00\x00" + struct.pack(
                        ">H", len(response) + 1) + header[6:7] + response
                    conn.sendall(frame)
        except (socket.timeout, OSError):
            return

    def _respond(self, pdu):
        function = pdu[0]
        if self.fail_read and function in (0x01, 0x02, 0x03, 0x04):
            self.fail_read = False
            return bytes([function | 0x80, 0x02])  # illegal data address
        if self.fail_write and function in (0x05, 0x06):
            self.fail_write = False
            return bytes([function | 0x80, 0x02])  # illegal data address
        if function in (0x03, 0x04):
            address, quantity = struct.unpack(">HH", pdu[1:5])
            values = [self.registers.get(address + i, 0) for i in range(quantity)]
            data = b"".join(struct.pack(">H", v) for v in values)
            return bytes([function, len(data)]) + data
        if function == 0x01:
            address, quantity = struct.unpack(">HH", pdu[1:5])
            bits = bytearray((quantity + 7) // 8)
            for i in range(quantity):
                if self.coils.get(address + i):
                    bits[i // 8] |= 1 << (i % 8)
            return bytes([function, len(bits)]) + bytes(bits)
        if function == 0x06:
            address, value = struct.unpack(">HH", pdu[1:5])
            self.written[address] = value
            return pdu  # the response echoes the request
        return bytes([function | 0x80, 0x01])  # illegal function

    @staticmethod
    def _recv_exact(conn, size):
        chunks = bytearray()
        while len(chunks) < size:
            chunk = conn.recv(size - len(chunks))
            if not chunk:
                return bytes(chunks)
            chunks.extend(chunk)
        return bytes(chunks)

    def close(self):
        self.server.close()
        self._thread.join(timeout=10)


class ConnectionStringTests(unittest.TestCase):
    """With an argument: the example talks to the given Modbus TCP device."""

    def test_talks_to_a_real_device_endpoint(self):
        peer = ScriptedPeer()
        try:
            result = run_example(f"modbus-tcp://127.0.0.1:{peer.port}")
        finally:
            peer.close()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("on = False", result.stdout)
        self.assertIn("count = 4660", result.stdout)
        self.assertIn("pi = 3.14", result.stdout)
        self.assertIn("wrote count = 17", result.stdout)
        self.assertIn("Disconnected", result.stdout)
        # The write reached the device: holding register 12 (wire 11) = 17.
        self.assertEqual({11: 17}, peer.written)

    def test_closes_the_connection_before_exiting(self):
        # The peer must see the disconnect (EOF). run_example() only returns
        # once the process is gone, and close() joins the peer thread, so the
        # flag is settled before the assertion. "Disconnected" is printed in a
        # finally block of the program, i.e. after the connection was
        # released and before the process exits.
        peer = ScriptedPeer()
        try:
            result = run_example(f"modbus-tcp://127.0.0.1:{peer.port}")
        finally:
            peer.close()
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("Disconnected", result.stdout)
        self.assertTrue(peer.disconnected)

    def test_closes_the_connection_when_the_read_fails(self):
        # Regression: the read-failure return used to bypass
        # connection.Close(); the peer must see the disconnect (EOF) and the
        # program must print "Disconnected" (finally block) before it exits.
        peer = ScriptedPeer(fail_read=True)
        try:
            result = run_example(f"modbus-tcp://127.0.0.1:{peer.port}")
        finally:
            peer.close()
        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("Read of", result.stderr)
        self.assertIn("Disconnected", result.stdout)
        self.assertTrue(peer.disconnected)

    def test_closes_the_connection_when_the_write_fails(self):
        # Regression: same as the read-failure test, for the write path.
        peer = ScriptedPeer(fail_write=True)
        try:
            result = run_example(f"modbus-tcp://127.0.0.1:{peer.port}")
        finally:
            peer.close()
        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("Write of", result.stderr)
        self.assertIn("Disconnected", result.stdout)
        self.assertTrue(peer.disconnected)


if __name__ == "__main__":
    unittest.main()