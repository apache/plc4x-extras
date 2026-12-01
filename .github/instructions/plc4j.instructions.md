---
paths: "plc4j/**"
applyTo: "plc4j/**"
---
<!-- GENERATED from .agents/rules/plc4j.md by .agents/sync-adapters.sh. Edit the source, then run it. -->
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

# plc4j (Java examples, integrations, tools)

- `plc4j/examples/` (one module per example, listed in `plc4j/examples/pom.xml`), `plc4j/integrations/`
  (`apache-kafka`, `apache-nifi`, `apache-calcite`), `plc4j/tools/` (`plc4x-server`, `opcua-server`).
- They build against the released PLC4X version in `plc4x.version` (root `pom.xml`). Moving to a newer PLC4X
  release is its own PR; a fix that needs unreleased library code waits for the release (AGENTS.md).
- Build and test one module: `./mvnw -P with-java -pl plc4j/<group>/<module> -am install`.
- An example stays minimal and runnable as documented in its README; it is what users copy. A change to its
  behaviour updates the README in the same PR.
- Integrations run inside other products (Kafka Connect, NiFi): close every PLC connection on every path,
  including failures and shutdown, and never block their worker threads without a timeout.
