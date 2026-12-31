---
name: farfield-project-check
description: Use when projectCheck, ratchet-baseline.txt, checkWhitespace, fixWhitespace, checkRoadmap, checkPython, Error Prone, ruff, trailing white space, a tab in an indentation, a missing final newline or a NUL byte in a source file is touched.
category: workflow
---

# Farfield project check

Run the check as `.\gradlew.bat projectCheck`, never as Gradle's `check`: with Stonecutter, `check` would compile every Minecraft version.

- `projectCheck` (defined at the end of the root `stonecutter.gradle`) runs `:core:test`, `:common:1.21.1:compileJava`, `checkPython`, `checkFileSizes`, `checkAdrNumbers` and `checkWhitespace`. Run it before each commit; CI runs the same task after the build.
- The ratchet, the ADR check, the white space check and the roadmap check run `uvx` on a pinned commit of the ci-workflows repository. Before writing a commit SHA into the build file, confirm with `git rev-parse` that the local HEAD of that repository equals its pushed branch head: `uvx` fetches the SHA from GitHub, so an unpushed SHA fails. A pin naming a commit of a pull request not merged yet is a defect to fix before the project's pull request merges: move it to the merged commit.
- `ratchet-baseline.txt` lists the source files already above 600 lines. No listed file may grow, no other file may cross the threshold, and an entry is never added or raised to make a check pass.
- When a listed file shrinks, the check fails until its entry is lowered: run `.\gradlew.bat updateFileSizes`. That task reuses the check's own file list; a hand-built `ratchet sizes --update` without the same pathspecs drops entries it no longer matches.
- A count written into `docs/STATUS.md` or a journal comes from the check's output, not from memory, and from the final tree: re-run the check after the last edit, since a count quoted before an ADR was added goes stale.
- `checkWhitespace` (ADR-187) is `ratchet whitespace` over the source files: it refuses trailing white space, a tab in an indentation and a missing final newline. `.\gradlew.bat fixWhitespace` repairs what it reports and names each file it touches: read their diff.
- There is no layout formatter. Do not propose one again without reading ADR-187: the trial and its numbers are there.
- `ratchet whitespace` stops the whole step on a source file holding a raw NUL byte ("not text, a NUL byte in: ..."). Write that character as the escape `\0` in the source, then re-run the check.
- A source file that crosses 600 lines fails `checkFileSizes` with `Split it: the baseline takes no new file`. Extract the part first, in a refactor commit that changes no behavior, prove the move by diff, then make the behavior change in its own commit (the 612-line `PreviewStore.java` went to 593 that way).
- Static analysis (ADR-188): Error Prone fails a Java compilation on its own error rules and on the seven rules named in `buildSrc/src/main/groovy/farfield-static-analysis.gradle`; its warnings are off. An eighth, `UnusedVariable` (ADR-203), runs in `api`, `core` and the 1.21.1 nodes only; what only another version reads takes `@SuppressWarnings("UnusedVariable")` with that version in a comment on its line. It is not applied to the 1.20.1 nodes: on a Java 17 compiler's processor path it fails that compiler at once. `checkPython` runs `ruff check` (pinned) over the Python files of `ruff.toml`.
- A finding is fixed; a rule is never turned off for one line without its reason on that line. In a file of `ratchet-baseline.txt`, a fix may not add a line: say the same in the same lines (a field typed `ConcurrentHashMap` instead of `Map` tells the rule a removal while iterating is safe).
- To list every finding at once (the first failing node stops the others), name the seven rules, and `UnusedVariable`, with `warn(...)` instead of `error(...)` for one run; `allErrorsAsWarnings` alone does not lower a rule named explicitly. Restore the convention after.
- A planted bug proves a new test fails only when the test itself is the red line. A red build can come from Error Prone or a compile error instead: read the failing test's name in the Gradle output or `core/build/test-results` before counting it as seen failing, and replant if it was another failure.
- A check that compiles every Minecraft version can fail on the network, not on the code: `:forge:1.20.1:createMinecraftArtifacts` failed with "Could not HEAD ... forge-1.20.1-47.4.29-userdev.jar ... Read timed out" while the six `common` nodes compiled. Read the "What went wrong" block first, re-run that node, and say so in the report; do not change the code for it.
- Report the check with its command and its output. A check not run is "not verified", with the reason.

Evidence of the design: the CLAUDE.md section on the check (ADR-186, ADR-187) and the ci-workflows pin, checked against the pushed head.
