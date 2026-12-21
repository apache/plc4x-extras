<!--
  Licensed to the Apache Software Foundation (ASF) under one
  or more contributor license agreements.  See the NOTICE file
  distributed with this work for additional information regarding copyright ownership.
  The ASF licenses this file to you under the Apache License, Version 2.0 (the
  "License"); you may not use this file except in compliance with the License.
  You may obtain a copy of the License at

      https://www.apache.org/licenses/LICENSE-2.0

  Unless required by applicable law or agreed to in writing, software
  distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
  WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
  License for the specific language governing permissions and limitations
  under the License.
-->

# Getting started example

The C# quick start for Apache PLC4X: the full lifecycle of one Modbus TCP
connection — register the driver, connect, read, write, disconnect. The same
program is quoted in the
[Getting Started with C#](https://plc4x.apache.org/plc4x/pre-release/users/getting-started/plc4cs.html)
documentation page; this directory is the buildable, tested source of that
code.

Without arguments the program starts its own Modbus TCP device on a loopback
socket (`LoopbackModbusDevice`), so it runs on any machine without hardware:

```sh
dotnet run --project getting-started.csproj
```

Pass a connection string to talk to a real device instead:

```sh
dotnet run --project getting-started.csproj -- modbus-tcp://192.168.23.30:502
```

The IP is a placeholder and must match the target.

## Build

The example currently builds against a PLC4X source checkout, rather than
published plc4net packages. CI uses commit
`052432e535ab09ec2087cd4bcf104b19b20d82ad` from `apache/plc4x`; a newer
revision (for example `develop`) works as well. Clone that repository
separately and check out the revision you want, then set `PLC4X_SOURCE_ROOT`
to its absolute path. Alternatively, pass `-p:Plc4xSourceRoot=<path>` to each
`dotnet` command. The checkout is a build dependency and is not copied into
this repository.

With the .NET 8 SDK or a compatible newer SDK, from this directory:

```sh
dotnet build getting-started.csproj
dotnet run --project getting-started.csproj --no-build
dotnet run --project getting-started.csproj --no-build -- modbus-tcp://192.168.23.30:502
```

Set `PLC4X_SOURCE_ROOT` with `export PLC4X_SOURCE_ROOT=/path/to/plc4x` on
Unix-like systems or `$env:PLC4X_SOURCE_ROOT = 'C:\path\to\plc4x'` in
PowerShell.

## Test

The hardware-free tests run the built program both ways: against the built-in
loopback device (no argument) and against a scripted Python Modbus TCP peer
(connection string argument):

```sh
dotnet build getting-started.csproj -c Release
python3 test_example.py -v
```