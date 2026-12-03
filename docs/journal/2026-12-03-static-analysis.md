# 2026-12-03: static analysis in the check

Branch `build/static-analysis`. The common rules ask for static analysis in each project's check; ADR-186 left it for a pull request of its own. This one adds Error Prone for the Java code and `ruff check` for the Python tools (ADR-188). Krios took the same tools and rules the same day, in its own pull request.

## Plan

Validated by the user, with each decision as recommended.

**Goal**: the check fails on a short list of Java defects that point at real bugs, and on ruff's default rules for Python.

**Approach**: the trial first, on a scratch copy of the sources outside the repository. Then, on this branch: the findings fixed, those that change no behavior first; Error Prone in a build convention and `ruff check` in `projectCheck`, with the decision that records the rules; the docs.

**Decisions**:

1. Error Prone holds a short list of rules as errors, and its warnings are off: every default rule meant hundreds of findings, most of them style.
2. `UnusedVariable` stays off: possible dead code, a batch of its own if wanted.
3. `projectCheck` compiles the 1.21.1 common node, so the check analyzes the shared Minecraft-facing code too, for about a minute when those sources changed.
4. `ruff check` with its default rules, every finding fixed, the archived skills left out.

**Test level**: each tool seen failing once on a planted fault, then the fault removed; the unit tests of `core`; the pull request's CI run read for the check's lines.

**Risks**: the 1.20.1 nodes run Java 17, where Error Prone does not run; a newer Error Prone can add rules that fail the build, so its version is pinned; the build gets slower, measured on CI before and after.

## Found

Error Prone 2.53.0 through the Gradle plugin `net.ltgt.errorprone` 5.2.0, and ruff 0.17.6, the latest of each, read from their repositories.

- The trial, with every default rule as a warning: 347 findings in 75 files of `api`, `core` and the 1.21.1 nodes, across 30 rules. The largest: `UnusedVariable` 71, `ReferenceEquality` 65, `OperatorPrecedence` 60, `ArrayRecordComponent` 37, `UnusedMethod` 26 (all of them on mixin methods). The 26.3 node adds 28 places of its own. Both Java 21 and Java 25 nodes compile with it.
- The 1.20.1 nodes fail at once with Error Prone, `UnsupportedClassVersionError` (class file version 65, Java 17 reads up to 61). Disabling the plugin's check on those compilations is not enough: the error comes from javac loading the plugin from the processor path. The convention is not applied to the Java 17 nodes at all.
- The chosen rules and Error Prone's own error rules gave 9 findings over every node of Java 21 and later, none in the loaders' own code: `IntLongMath` 3, `FutureReturnValueIgnored` 2, `ModifyCollectionInEnhancedForLoop` 1, `NarrowCalculation` 1, and two of the error rules, `ReturnValueIgnored` 1 and `IdentityBinaryExpression` 1.
- One is a bug: `LodPipeline`'s maintenance runs every quarter of a second on a scheduled executor whose future was dropped, and its per-level report ran outside the `try` that logs a failure. A report that threw would have ended the LOD store's maintenance (flushes, coarse levels, syncs) for the rest of the session, with nothing in the log.
- The others change no behavior. `ModifyCollectionInEnhancedForLoop` in `PreviewLayer.applyHeld` iterates a `ConcurrentHashMap`, whose view a removal does not break; the field typed `Map` hid that from the rule. `FeatureBudget`'s average before the margin was an integer division, but its threshold (500,000 ns over a margin of 1.25) is a whole 400,000, so the comparison comes out the same. `LodWorldTest`'s `from.epoch() == from.epoch()` called the method twice on purpose, to see the epoch kept; it is written so now.
- `ruff check`: 22 findings, 6 of them in the archived skills, which are left out. ruff 0.17 also reads the code blocks of Markdown files unless told not to: `ruff.toml` holds it to `*.py`. No Python file has a shebang, so `EXE001`, a rule ruff applies on Linux only, has nothing to report.
- To list every finding in one run, the build's first failure stops the nodes that depend on it. `allErrorsAsWarnings` does not lower the rules the convention names: they were named with `warn(...)` for that run.

## Done

- `core`: three `int` sums widened before they are assigned to a `long` (`LooksCache`, a test, a benchmark); the epoch assertion of `LodWorldTest` written as two.
- `common`, no behavior changed: `FeatureBudget`'s division in `double`; `CpuUsage`'s scheduled future held in a variable, since its task logs its own failures; `SandboxRegion` asks whether a class declares a method through a small helper instead of a call whose result it dropped; `PreviewLayer.heldMasks` typed `ConcurrentHashMap`. `PreviewLayer` is above 600 lines: the type changes on the same line.
- The Python tools: files closed by `with`, `%` formats written as f-strings or `format` with the same output, unused unpacked values named `_`, `endswith` on a tuple, imports sorted.
- The fix: `LodPipeline.maintain` runs the report in a `try` of its own that logs its failure, so a failure never ends the schedule and the level's flush still runs. Then, in a commit of its own, the scheduled future held in a variable, as in `CpuUsage`: its comment is true only once the fix is in.
- The build: the convention `farfield-static-analysis`, applied by `farfield-java` (`api`, `core`) and by `multiloader-common` on the nodes of Java 21 and later; `checkPython` and `:common:1.21.1:compileJava` in `projectCheck`; `ruff.toml`. ADR-188, `CLAUDE.md`, `STATUS.md`, the `farfield-project-check` skill.

## Verified

- Every node compiles with Error Prone and the rules as errors, the 1.20.1 nodes without it: `compileJava` of `api`, `core`, `common`, `fabric`, `neoforge` and `forge` at every version, `compileTestJava` and `compileJmhJava` of `core`.
- `projectCheck`, clean, on Windows: `All checks passed!` for ruff, `ratchet adr: 188 decisions in docs\adr, no number used twice`, `ratchet sizes: 328 files checked, 19 over 600 lines, none grew`, `ratchet whitespace: 328 files checked, clean`, the `core` tests (294, no failure), `BUILD SUCCESSFUL`.
- It fails when it must. Planted, then removed, each file back byte for byte: the `long` cast taken out of `LooksCache` (`LooksCache.java:167: error: [IntLongMath]`, `:core:compileJava` failed), an unused import in a Python script (`F401`, `:checkPython` failed); then, alone since `common` waits for `core`, the log call taken out of a `catch` in `CpuUsage` (`CpuUsage.java:102: error: [EmptyCatch]`, `:common:1.21.1:compileJava` failed).
- The Python scripts' five format strings give the same text as before, each checked on sample values.

## Not verified

- The maintenance fix in a running game: no test level reaches `LodPipeline` (it needs a server or a client), and the path it changes runs only when a report throws, which no run has shown.
- `LodWorldTest` reads the epoch twice after the last ingest: it shows the epoch kept across calls, not across a new version. Left as it was meant; a stronger test is a change of its own.
- The Python tools after ruff's changes: not run; their format strings were checked on sample values.
- The check on Linux and the build time before and after: the pull request's CI run shows them.

## Tried and ruled out

- Every default rule of Error Prone as an error: hundreds of findings, most of them style on this code.
- Turning Error Prone off on the 1.20.1 compilations through the plugin's `enabled` setting: javac still loads it from the processor path and fails.
- The report inside the level's existing `try`: a failing report would then have skipped that level's flush and sync too (the review's remark).
- Splitting `applyHeld`'s loop into an explicit iterator in `PreviewLayer`, a file above 600 lines: one more line, where the field's type says the same.
