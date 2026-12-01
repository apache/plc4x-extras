---
paths: "plc4go/**"
applyTo: "plc4go/**"
---
<!-- GENERATED from .agents/rules/plc4go.md by .agents/sync-adapters.sh. Edit the source, then run it. -->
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

# plc4go (Go examples and tools)

- Module `github.com/apache/plc4x-extras/plc4go` (`plc4go/go.mod`), using `github.com/apache/plc4x/plc4go` at the
  version pinned there. Moving that pin is its own change: `go get github.com/apache/plc4x/plc4go@<commit>`, then
  `go mod tidy`, build and test.
- `examples/`, `tools/plc4xbrowser` (terminal UI), `tools/plc4xpcapanalyzer` (parses captures with the plc4go
  drivers).
- Build tools are in `tools.mod`, run as `go tool -modfile=tools.mod <tool>`. The Maven build of `plc4go`
  (`./mvnw -P with-go -pl plc4go install`) runs `go generate`, mockery (`.mockery.yaml`), `go fmt` and the tests
  (`gotestsum -- ./...`); commit what it regenerates. Quick loop: `cd plc4go && go test ./tools/<tool>/...`.
- Goroutines a tool starts end when it stops: tie them to a context and wait for them.
