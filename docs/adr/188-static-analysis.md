# ADR-188 — Static analysis: Error Prone and ruff, a short list of rules

Status: accepted, 2026-12-03. Amends ADR-186 (the check gains two steps).

- **Context**: the common rules (ADR-185) ask for static analysis in the check; ADR-186 and ADR-187 left it for a pull request of its own. Both tools were tried on a copy of the sources first, and the user chose the rules on the trial's numbers.
- **Decision**:
  - Java: Error Prone runs in every Java compilation of `api`, `core` and the Minecraft nodes of Java 21 and later (the convention `buildSrc/src/main/groovy/farfield-static-analysis.gradle`). It fails the compilation on its own error rules and on seven named rules that point at real bugs: `EmptyCatch`, `FutureReturnValueIgnored`, `IntLongMath`, `ListRemoveAmbiguous`, `MissingOverride`, `ModifyCollectionInEnhancedForLoop`, `NarrowCalculation`. Its warnings are off.
  - The 1.20.1 nodes (Java 17) compile without it: Error Prone runs on Java 21 and later, and its mere presence on a Java 17 compiler's processor path fails that compiler at once. Their own code (Stonecutter branches for 1.20.1, the `forge` project) is not analyzed; the shared sources are, in the other nodes.
  - `projectCheck` compiles `:common:1.21.1` beside `:core:test`, so the check analyzes the shared Minecraft-facing code, not only the engine. CI's build compiles every node, so it analyzes the rest.
  - Python: `ruff check` with its default rules over the Python files, the archived skills left out (`ruff.toml`), as the task `checkPython` of `projectCheck`.
  - A finding is fixed. A rule is never turned off for one line without its reason on that line.
  - Pinned: Error Prone 2.53.0, its plugin 5.2.0, ruff 0.17.6. A newer version can add rules that fail the build, so one is raised on purpose, in a commit of its own.
- **What the trial measured**, Error Prone with all its default rules, warnings included: 347 findings in 75 files of `api`, `core` and the 1.21.1 nodes, across 30 rules (`UnusedVariable` 71, `ReferenceEquality` 65, `OperatorPrecedence` 60, `ArrayRecordComponent` 37, `UnusedMethod` 26, every one on a mixin method); the 26.3 node adds 28 places of its own. Most are style on this code. The rules chosen and Error Prone's own error rules gave 9 findings over every node; `ruff check` gave 16 outside the archived skills.
- **Rejected**: every default warning as an error, which meant hundreds of findings to fix or silence, most of them style.
- **Left off**: `UnusedVariable` and `UnusedMethod`. The second reports mixin methods, which the game calls by injection. Dead code is a batch of its own, if the user wants one.
- **Not tried**: SpotBugs and PMD. Checkstyle checks layout, which ADR-187 leaves out.
