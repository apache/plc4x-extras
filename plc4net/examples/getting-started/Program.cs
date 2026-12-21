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
using System.Globalization;
using System.Threading.Tasks;
using org.apache.plc4net;
using org.apache.plc4net.api;
using org.apache.plc4net.api.value;
using org.apache.plc4net.drivers.modbus;
using org.apache.plc4net.exceptions;
using org.apache.plc4net.spi.drivers.messages;
using org.apache.plc4net.spi.model.values;
using org.apache.plc4net.spi.transports;
using org.apache.plc4net.types;

namespace org.apache.plc4net.examples.getting.started
{
    /// <summary>
    /// The getting started example for PLC4NET: the full lifecycle of one
    /// Modbus TCP connection — register the driver, connect, read, write,
    /// disconnect.
    ///
    /// Without arguments it starts the built-in <see cref="LoopbackModbusDevice"/>
    /// on a loopback socket, so it runs on any machine without hardware.
    /// Pass a connection string to talk to a real device instead:
    ///
    ///   dotnet run --project getting-started.csproj -- modbus-tcp://192.168.23.30:502
    /// </summary>
    public static class Program
    {
        public static async Task<int> Main(string[] args)
        {
            // Without a connection string, start the built-in device so the
            // example runs without any hardware.
            var device = args.Length == 0 ? new LoopbackModbusDevice() : null;
            using var _ = device;

            string connectionString;
            if (device == null)
            {
                connectionString = args[0];
            }
            else
            {
                // Seed the device so the example prints the same values on every run.
                device.Coils[7] = true;                 // coil 8
                device.Registers[11] = unchecked((ushort)-42); // holding register 12, read as INT
                device.Registers[25] = 0x4048;          // holding registers 26/27, read as REAL
                device.Registers[26] = 0xF5C3;          // big-endian float 3.14
                connectionString =
                    $"modbus-tcp://127.0.0.1:{device.Port}?default-unit-identifier=1&request-timeout-ms=3000";
            }

            try
            {
                return await RunAsync(connectionString);
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine($"FAILED: {ex.Message}");
                return 1;
            }
        }

        /// <summary>The full PLC4NET lifecycle against one connection string.</summary>
        public static async Task<int> RunAsync(string connectionString)
        {
            // 1. Register the driver your program needs. The driver brings its
            //    transports (tcp, udp, tls) with it; without this step the
            //    connection fails with "No driver registered for protocol
            //    'modbus-tcp'".
            PlcDriverManager.Instance.RegisterDriver(new ModbusTcpDriver(new DefaultTransportManager()));

            // 2. Connect. The driver manager picks the driver from the scheme
            //    of the connection string (modbus-tcp://, s7://, slmp://, ...).
            IPlcConnection connection;
            try
            {
                connection = PlcDriverManager.Instance.GetConnection(connectionString);
            }
            catch (PlcConnectionException ex)
            {
                Console.Error.WriteLine($"FAILED to connect: {ex.Message}");
                return 1;
            }

            Console.WriteLine($"Connected to {connectionString}");
            // Release the connection on every exit path, not just success and
            // unexpected exceptions: the read- and write-failure returns below
            // would otherwise leave it open. Dispose() calls Close(), which is
            // idempotent, so the explicit Close() below is safe as well.
            using (connection)
            {
                try
                {
                    // 3. Build a read request and add one entry per tag. A tag is
                    //    the PLC4X address in the form `address:datatype`.
                    var tags = new[]
                    {
                        (Name: "on", Address: "coil:8"),
                        (Name: "count", Address: "holding-register:12:INT"),
                        (Name: "pi", Address: "holding-register:26:REAL"),
                    };
                    var readBuilder = connection.ReadRequestBuilder!;
                    foreach (var tag in tags)
                    {
                        readBuilder.AddTagAddress(tag.Name, tag.Address);
                    }

                    // 4. Execute the read request and wait for the response.
                    var readResponse = (DefaultPlcReadResponse)await readBuilder.Build().ExecuteAsync();

                    // 5. Check the per-tag response code and print the values.
                    foreach (var tag in tags)
                    {
                        if (readResponse.GetResponseCode(tag.Name) != PlcResponseCode.Ok)
                        {
                            Console.Error.WriteLine($"Read of {tag.Address} failed");
                            return 1;
                        }
                        Console.WriteLine(
                            $"  {tag.Name} = {Format(readResponse.GetValue(tag.Name)!)}  ({tag.Address})");
                    }

                    // 6. Write one value: build the write request, execute it,
                    //    check the per-tag response code.
                    var writeBuilder = connection.WriteRequestBuilder!;
                    writeBuilder.AddTag("count", "holding-register:12:INT", (short)17);
                    var writeResponse = (DefaultPlcWriteResponse)await writeBuilder.Build().ExecuteAsync();
                    if (writeResponse.GetResponseCode("count") != PlcResponseCode.Ok)
                    {
                        Console.Error.WriteLine("Write of holding-register:12:INT failed");
                        return 1;
                    }
                    Console.WriteLine("  wrote count = 17  (holding-register:12:INT)");

                    // 7. Disconnect and release the connection. The
                    //    using-scope around this method does the same on
                    //    every other exit path, so the connection is
                    //    released no matter how the run ends.
                    connection.Close();
                    return 0;
                }
                catch (Exception ex)
                {
                    // The using-scope above releases the connection; no need to
                    // close it here again.
                    Console.Error.WriteLine($"FAILED: {ex.Message}");
                    return 1;
                }
                finally
                {
                    // Print on every exit path, so the output always shows
                    // that the connection was released — including after a
                    // read or write failure.
                    Console.WriteLine("Disconnected");
                }
            }
        }

        private static string Format(IPlcValue value)
        {
            return value switch
            {
                PlcBOOL b => b.GetBool().ToString(CultureInfo.InvariantCulture),
                PlcINT i => i.GetShort().ToString(CultureInfo.InvariantCulture),
                PlcREAL r => r.GetFloat().ToString("0.##", CultureInfo.InvariantCulture),
                _ => value.GetType().Name,
            };
        }
    }
}