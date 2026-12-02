---
name: farfield-project-check
description: Use when projectCheck or ratchet-baseline.txt is touched.
category: workflow
---

# Farfield project check

Run the check as `.\gradlew.bat projectCheck`, never as Gradle's `check`: with Stonecutter, `check` would compile every Minecraft version.

- `projectCheck` (defined at the end of the root `stonecutter.gradle`) runs `:core:test`, `checkFileSizes` and `checkAdrNumbers`. Run it before each commit; CI runs the same task after the build.
- The ratchet and the ADR check run `uvx` on a pinned commit of the ci-workflows repository. Before writing a commit SHA into the build file, confirm with `git rev-parse` that the local HEAD of that repository equals its pushed branch head: `uvx` fetches the SHA from GitHub, so an unpushed SHA fails. A pin naming a commit of a pull request not merged yet is a defect to fix before the project's pull request merges: move it to the merged commit.
- `ratchet-baseline.txt` lists the source files already above 600 lines. No listed file may grow, no other file may cross the threshold, and an entry is never added or raised to make a check pass.
- When a listed file shrinks, the check fails until its entry is lowered: run `.\gradlew.bat updateFileSizes`. That task reuses the check's own file list; a hand-built `ratchet sizes --update` without the same pathspecs drops entries it no longer matches.
- A count written into `docs/STATUS.md` or a journal comes from the check's output, not from memory, and from the final tree: re-run the check after the last edit, since a count quoted before an ADR was added goes stale.
- The check has no formatter and no static analysis yet: each one joins it in its own pull request.
- Report the check with its command and its output. A check not run is "not verified", with the reason.

Evidence of the design: the CLAUDE.md section on the check (ADR-186) and the ci-workflows pin, checked against the pushed head.