//
// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information regarding copyright ownership.
// The ASF licenses this file to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   https://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
// WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  See the
// License for the specific language governing permissions and limitations
// under the License.
//

using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Threading;
using System.Threading.Tasks;

namespace org.apache.plc4net.examples.getting.started
{
    /// <summary>
    /// A minimal Modbus TCP device on a loopback socket. It serves coils,
    /// discrete inputs, holding registers and input registers (functions 1-6)
    /// so the getting started example can run without any hardware.
    /// </summary>
    public sealed class LoopbackModbusDevice : IDisposable
    {
        private readonly TcpListener _listener = new TcpListener(IPAddress.Loopback, 0);
        private readonly CancellationTokenSource _stop = new CancellationTokenSource();
        private readonly List<TcpClient> _clients = new List<TcpClient>();
        private readonly Task _acceptLoop;

        /// <summary>Holding registers, indexed by wire address (tag address minus one).</summary>
        public ushort[] Registers { get; } = new ushort[1000];

        /// <summary>Coils, indexed by wire address (tag address minus one).</summary>
        public bool[] Coils { get; } = new bool[1000];

        /// <summary>Input registers, indexed by wire address (tag address minus one).</summary>
        public ushort[] InputRegisters { get; } = new ushort[1000];

        /// <summary>Discrete inputs, indexed by wire address (tag address minus one).</summary>
        public bool[] DiscreteInputs { get; } = new bool[1000];

        public LoopbackModbusDevice()
        {
            _listener.Start();
            _acceptLoop = Task.Run(AcceptLoop);
        }

        /// <summary>The port the device is listening on.</summary>
        public int Port => ((IPEndPoint)_listener.LocalEndpoint).Port;

        public void Dispose()
        {
            _stop.Cancel();
            _listener.Stop();
            lock (_clients)
            {
                foreach (var client in _clients)
                {
                    client.Close();
                }
                _clients.Clear();
            }
            try
            {
                _acceptLoop.Wait(2000);
            }
            catch (AggregateException)
            {
                // The accept loop ends with an exception when the listener stops.
            }
        }

        private async Task AcceptLoop()
        {
            try
            {
                while (!_stop.IsCancellationRequested)
                {
                    var client = await _listener.AcceptTcpClientAsync().ConfigureAwait(false);
                    lock (_clients)
                    {
                        _clients.Add(client);
                    }
                    _ = Task.Run(() => Serve(client));
                }
            }
            catch (Exception) when (_stop.IsCancellationRequested)
            {
                // Shutting down.
            }
            catch (ObjectDisposedException)
            {
                // The listener was stopped.
            }
            catch (SocketException)
            {
                // The listener was stopped.
            }
        }

        private void Serve(TcpClient client)
        {
            try
            {
                var stream = client.GetStream();
                while (true)
                {
                    var header = new byte[7]; // MBAP header + unit identifier
                    stream.ReadExactly(header, 0, header.Length);
                    var length = (header[4] << 8) | header[5];
                    var pdu = new byte[length - 1];
                    stream.ReadExactly(pdu, 0, pdu.Length);

                    var response = Respond(pdu);
                    var frame = new byte[7 + response.Length];
                    frame[0] = header[0];
                    frame[1] = header[1];
                    frame[4] = (byte)((response.Length + 1) >> 8);
                    frame[5] = (byte)(response.Length + 1);
                    frame[6] = header[6];
                    Array.Copy(response, 0, frame, 7, response.Length);
                    stream.Write(frame, 0, frame.Length);
                    stream.Flush();
                }
            }
            catch (Exception) when (_stop.IsCancellationRequested)
            {
                // Shutting down.
            }
            catch (IOException)
            {
                // The client went away.
            }
            catch (ObjectDisposedException)
            {
                // The client was closed.
            }
            finally
            {
                // Release the client socket and drop it from the tracking
                // list, whatever ended the connection (client went away,
                // shutdown, or an error in the loop above).
                lock (_clients)
                {
                    _clients.Remove(client);
                }
                client.Dispose();
            }
        }

        private byte[] Respond(byte[] pdu)
        {
            var function = pdu[0];
            var address = (pdu[1] << 8) | pdu[2];
            switch (function)
            {
                case 0x01: return ReadBits(Coils, address, pdu);
                case 0x02: return ReadBits(DiscreteInputs, address, pdu);
                case 0x03: return ReadRegisters(Registers, address, pdu);
                case 0x04: return ReadRegisters(InputRegisters, address, pdu);
                case 0x05: return WriteCoil(address, pdu);
                case 0x06: return WriteRegister(address, pdu);
                default: return Exception(function, 0x01); // illegal function
            }
        }

        private byte[] ReadBits(bool[] table, int address, byte[] pdu)
        {
            var quantity = (pdu[3] << 8) | pdu[4];
            if (address + quantity > table.Length)
            {
                return Exception(pdu[0], 0x02); // illegal data address
            }

            var bytes = new byte[2 + (quantity + 7) / 8];
            bytes[0] = pdu[0]; // the function code is part of the response PDU
            bytes[1] = (byte)((quantity + 7) / 8);
            lock (table)
            {
                for (var i = 0; i < quantity; i++)
                {
                    if (table[address + i])
                    {
                        bytes[2 + i / 8] |= (byte)(1 << (i % 8));
                    }
                }
            }
            return bytes;
        }

        private byte[] ReadRegisters(ushort[] table, int address, byte[] pdu)
        {
            var quantity = (pdu[3] << 8) | pdu[4];
            if (address + quantity > table.Length)
            {
                return Exception(pdu[0], 0x02); // illegal data address
            }

            var bytes = new byte[2 + quantity * 2];
            bytes[0] = pdu[0]; // the function code is part of the response PDU
            bytes[1] = (byte)(quantity * 2);
            lock (table)
            {
                for (var i = 0; i < quantity; i++)
                {
                    var value = table[address + i];
                    bytes[2 + i * 2] = (byte)(value >> 8);
                    bytes[3 + i * 2] = (byte)(value & 0xFF);
                }
            }
            return bytes;
        }

        private byte[] WriteCoil(int address, byte[] pdu)
        {
            if (address >= Coils.Length)
            {
                return Exception(pdu[0], 0x02); // illegal data address
            }
            if (pdu[3] != 0xFF && pdu[3] != 0x00)
            {
                return Exception(pdu[0], 0x03); // illegal data value
            }
            lock (Coils)
            {
                Coils[address] = pdu[3] == 0xFF;
            }
            return pdu; // the response echoes the request
        }

        private byte[] WriteRegister(int address, byte[] pdu)
        {
            if (address >= Registers.Length)
            {
                return Exception(pdu[0], 0x02); // illegal data address
            }
            lock (Registers)
            {
                Registers[address] = (ushort)((pdu[3] << 8) | pdu[4]);
            }
            return pdu; // the response echoes the request
        }

        private static byte[] Exception(byte function, byte code)
            => new byte[] { (byte)(function | 0x80), code };
    }
}