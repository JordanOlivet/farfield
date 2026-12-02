# 2026-12-03: no layout formatter, a white space hygiene check

Branch `build/whitespace-hygiene`. The common rules asked for a formatter in the check. Its trial happened on Krios, the user's other project, on 2026-12-02; this is what comes of it here.

## Plan

Validated by the user in two steps: first a formatter on both projects, Krios before Farfield; then, after he read Krios's pull request, no formatter and a small hygiene check.

**Goal**: `projectCheck` refuses trailing white space, a tab in an indentation and a missing final newline, and nothing more about layout.

**Approach**: `ratchet whitespace`, a third command of the shared tool the file size ratchet comes from, pinned to the tag that holds it. One task to check, one to repair, over the pathspecs the ratchet already uses.

**Test level**: the tool has its own tests in its repository. Here the check must fail on planted faults and pass again once repaired.

**Risks**: a tab or a trailing blank that is meant (the inside of a text block, a `<<-` heredoc) would be reported, and changed by the repair. No source file has one today, and the repair names each file it touches.

## Found

- The formatter trial, on a scratch copy of the 279 Java files: palantir-java-format and google-java-format rewrite the Stonecutter comments in 22 of the 24 files that hold them and refuse two files. Eclipse's formatter leaves them alone and changes 122 files. The numbers are in ADR-187.
- The first run of the hygiene check was refused on one file: `forge/.../ForgeNetwork.java` held a raw NUL character in a string literal. Git had been treating that source file as binary. No other source file holds one.
- Apart from that file, the sources were clean: 327 files, no trailing white space, no indentation tab, every final newline there.

## Done

- `ForgeNetwork.java`: the raw NUL character of its string literal is written `"\0"`, in a commit of its own that changes no behavior.
- `checkWhitespace`, a task of `projectCheck`, and `fixWhitespace`, at the end of `stonecutter.gradle`. The pin of the shared tool moves to its tag `v1.0.20`, which holds the command.
- ADR-187, `CLAUDE.md`, `docs/STATUS.md` and the project's check skill.

## Verified

- The two spellings of the NUL character give the same class: a one-method class compiled once with each, by the machine's `javac`, gives two class files that are byte-identical. The Forge 1.20.1 node compiles with the new spelling.
- `.\gradlew.bat projectCheck` on Windows: `ratchet adr: 187 decisions in docs\adr, no number used twice`, `ratchet sizes: 327 files checked, 19 over 600 lines, none grew`, `ratchet whitespace: 327 files checked, clean`, `BUILD SUCCESSFUL`.
- The check fails when it must. Planted, then removed: a trailing space and an indentation tab in `MipBuilder.java`, a shader left without its final newline. `Task :checkWhitespace FAILED`, each file named with the line of its first fault, `2 of 327 files to repair (--fix)`. `fixWhitespace` repaired both, and each file came back to its committed content, byte for byte.

## Not verified

- The check on Linux with the new step: the pull request's CI run shows it.
- The Forge jar in a game with the new spelling: not run. The identical class files stand in for it.
- No hot path is touched.

## Tried and ruled out

- Leaving `ForgeNetwork.java` out of the check with a pathspec: the file would have stayed binary for git, with no readable diff in a review.
- A check of git alone (`git diff --check`): it does not see a missing final newline, and repairs nothing.
