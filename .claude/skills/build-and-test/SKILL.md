---
name: build-and-test
description: Use when building or testing code in PLC4X Extras — the Maven wrapper commands per language, scoping a build to one module, and the .NET tools that build with dotnet.
---
<!-- GENERATED from .agents/skills/build-and-test/SKILL.md by .agents/sync-adapters.sh. Edit the source, then run it. -->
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

# Build and test

Always `./mvnw` (Maven 4, pinned in `.mvn/wrapper/maven-wrapper.properties`) with Java 21. Scope every build
to the module you changed; CI builds each language in full.

| Language | Build and test one module                                        | Quick loop                                      |
|----------|------------------------------------------------------------------|-------------------------------------------------|
| Java     | `./mvnw -P with-java -pl plc4j/<group>/<module> -am install`     | `./mvnw -P with-java -pl plc4j/<group>/<module> test -Dtest=<Class>` |
| Go       | `./mvnw -P with-go -pl plc4go install`                           | `cd plc4go && go test ./tools/<tool>/...`        |
| C        | `./mvnw -P with-c -pl plc4c -am install`                         | rerun the Maven command                          |
| .NET     | the commands of the tool's workflow (`plc4net` rule)             | the same                                         |

- After one successful run, `-o` (offline) skips the dependency checks; a Java test filter with `-am` needs
  `-Dsurefire.failIfNoSpecifiedTests=false`.
- RAT (license headers) runs in phase `verify`, so `install` covers it.
- Report results as they are: the commands run, failing tests with their output, and what was not run.
- Examples and tools that connect to a PLC are not run against real equipment unless the human asks for it.
