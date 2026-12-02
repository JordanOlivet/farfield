# ADR-186 — The check: the engine's tests, a file size ratchet, the ADR numbers

Status: accepted, 2026-12-02. Follows ADR-185.

- **Context**: the common rules ask each project for one check command, run
  before each commit and by CI: format, static analysis, fast tests and a
  file size ratchet. Farfield had none: CI built the jars, and the `core`
  tests ran as a part of `build`. 19 source files are over 600 lines, from
  `LodRenderer.java` (5,614) to `MipBuilder.java` (616), and nothing kept
  them from growing.
- **Decision**:
  - The check is `gradlew projectCheck`: `:core:test`, `checkFileSizes` and
    `checkAdrNumbers`, tasks of the root build file. It is not named
    `check`: Gradle's own `check` runs in every project, and would compile
    every Minecraft version's node.
  - File sizes: a source file (Java, Groovy, Gradle, shaders, Python, shell
    and batch scripts) stays under 600 lines. `ratchet-baseline.txt` lists
    the files already above, with their size. A file that is not listed may
    not pass the threshold, a listed file may not grow, and when one
    shrinks the check fails until its entry is lowered (`gradlew
    updateFileSizes`, which runs the ratchet's `--update` over the same
    files). An entry is never added or raised to make the check pass. A
    change that touches a listed file first extracts the part concerned, in
    a commit of its own that changes no behavior.
  - ADR numbers: the check fails when two files of `docs/adr/` share one.
  - Both come from `ratchet`, a command of the shared CI workflows
    repository (`JordanOlivet/ci-workflows`), run through `uvx` and pinned
    to a commit in `stonecutter.gradle`. The check therefore needs
    [uv](https://docs.astral.sh/uv/) on the machine, and the network until
    uv has cached that commit.
  - CI runs the same command: `build.yml` gives it to the shared workflow
    as `checks`, after the build.
- **Rejected**: a git pre-commit hook (slow with Gradle, and to enable on
  every clone); a hard threshold with no baseline (it would force splitting
  untested code at once); a copy of the script in this repository (several
  projects use it).
- **Not done**: a formatter and static analysis, each in a pull request of
  its own; the integration and end-to-end test levels, absent (`CLAUDE.md`,
  "Test levels").
- **Checked** (2026-12-02, Windows, `gradlew projectCheck --no-daemon`):
  - Clean: `ratchet adr: 186 decisions in docs\adr, no number used twice`,
    `ratchet sizes: 327 files checked, 19 over 600 lines, none grew`,
    `:core:test`, `BUILD SUCCESSFUL` (2 min 2 s the first time in a new
    worktree, 11 s after).
  - With three violations planted, then removed: `checkFileSizes` failed on
    a listed file made one line longer (`MipBuilder.java: grew from 616 to
    617 lines`) and on a new file of 601 lines (`over the threshold of
    600`); `checkAdrNumbers` failed on a second file numbered 185 (`number
    185 is used by 185-planted.md, 185-the-common-process-rules.md`);
    `BUILD FAILED`.
  - `updateFileSizes` on the clean tree: `19 entries before, 19 after`,
    and `ratchet-baseline.txt` unchanged.
