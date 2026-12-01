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

# GitHub Copilot instructions

<!-- GENERATED from AGENTS.md by .agents/sync-adapters.sh. Edit AGENTS.md, then run it. -->

Base rules for every agent: [AGENTS.md](../AGENTS.md). Rules for certain files load by path from
`.github/instructions/` (generated from `.agents/rules/`): `github`, `plc4go`, `plc4j`, `plc4net`. Procedures are skills in
`.agents/skills/` (AGENTS.md, "Task → Skill Routing").

## Review-critical rules

The AGENTS.md sections marked *(review-critical)*: what a review can check in a diff, a commit message or a PR title.

### ⛔ Library changes go to apache/plc4x first

Code here uses the PLC4X libraries as released or pinned: Java through `plc4x.version` in `pom.xml` (a release),
Go through the `github.com/apache/plc4x/plc4go` version in `plc4go/go.mod`, the .NET tools through a checkout of
`apache/plc4x` (`Plc4xSourceRoot`). A bug or missing feature in a driver, the API or a protocol is fixed in
`apache/plc4x` (in every language it affects, per that repository's rules); this repository then moves to the
version that has it. Never copy or patch library code here.

### ⛔ Every new file carries the Apache license header

ASF policy; the RAT check (`apache-rat-plugin`, phase `verify`) fails the build without it. Copy the header in the
file's comment syntax from a neighbouring file (Markdown: an HTML comment, after the frontmatter if there is
one). Do not add a file to the RAT excludes to make the check pass. Never copy code or text from a source whose
license is not Apache-compatible ([ASF third-party policy](https://www.apache.org/legal/resolved.html),
[generative tooling guidance](https://www.apache.org/legal/generative-tooling.html)). A new dependency's
license is named in the PR body; Category X (GPL, LGPL, AGPL, …) is not used.

### ⛔ Commit messages and PR titles follow Conventional Commits

```
<type>(<scope>): <summary>
```

- **type**: `feat`, `fix`, `docs`, `test`, `refactor`, `perf`, `build`, `ci`, `chore`, `revert`
- **scope**: the module touched (`nifi-integration`, `plc4net`, `tools`), `deps` for dependencies
- **summary**: lowercase, imperative, no trailing period, says what changed

Pull requests are squash-merged: the PR title becomes the commit subject on `develop`.

### ⛔ Generative-AI assistance is disclosed

A contribution produced with the help of a generative AI tool says so, as the
[ASF generative tooling guidance](https://www.apache.org/legal/generative-tooling.html) recommends: a
`Generated-by: <name of tool> <version>` token in the commit message (a trailer line at the end) and a note in
the PR description. The tool's terms must not restrict use of its output in ways that conflict with the Open
Source Definition, and its output must not include third-party material that is not used with permission; the
guidance has the exact conditions.

### ⛔ Tests come with the change

New behaviour and bug fixes come with a test that fails without the change. Integrations and tools release
every resource (connections, threads, goroutines) they open, on error paths too.
