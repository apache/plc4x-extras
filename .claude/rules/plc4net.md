---
paths: "plc4net/**"
applyTo: "plc4net/**"
---
<!-- GENERATED from .agents/rules/plc4net.md by .agents/sync-adapters.sh. Edit the source, then run it. -->
<!--
  Licensed to the Apache Software Foundation (ASF) under one
  or more contributor license agreements.  See the NOTICE file
  distributed with this work for additional information
  regarding copyright ownership.  The ASF licenses this file
  to you under the Apache License, Version 2.0 (the
  "License"); you may not use this file except in compliance
  with the License.  You may obtain a copy of the License at

      https://www.apache.org/licenses/LICENSE-2.0

  Unless required by applicable law or agreed to in writing,
  software distributed under the License is distributed on an
  "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
  KIND, either express or implied.  See the License for the
  specific language governing permissions and limitations
  under the License.
  -->

# plc4net (.NET tools)

- `plc4net/tools/modbus-verify`, `plc4net/tools/s7-verify` (command-line tools that exercise the plc4net drivers
  against a device), `plc4net/tools/modbus-tcp-sim` (a Python Modbus TCP simulator) and
  `plc4net/examples/getting-started` (the C# quick start quoted in the documentation; runs against its own
  built-in loopback Modbus device when started without arguments). Not part of the Maven build; each has its
  own workflow (`.github/workflows/dotnet-platform.yml`, `plc4net-*.yml`).
- The verification tools compile against an `apache/plc4x` checkout: set `PLC4X_SOURCE_ROOT` or pass
  `-p:Plc4xSourceRoot=<path>` (the tool's README names the commit it was verified with). Driver bugs found with
  them are fixed in `apache/plc4x`.
- Build and test as the workflows do, e.g. `dotnet build plc4net/tools/s7-verify/s7-verify.csproj -c Release`,
  `python plc4net/tools/s7-verify/test_cli.py -v`, `python -m unittest discover -s plc4net/tools/modbus-tcp-sim -v`,
  `python plc4net/examples/getting-started/test_example.py -v`.
- **Never run a tool against a real device** unless the human asks for it and names the device; never use a
  write option (`--write-*`) on your own. Writes change values on industrial equipment.
