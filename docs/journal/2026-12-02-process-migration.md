# 2026-12-02: the common process rules, applied to Farfield

Branch `chore/process-migration`. Farfield is the pilot of the rules every project of the user follows from now on (process, code quality, tests, project memory). They live in his Claude setup; this file records what their application changes here.

## Plan

Validated by the user before any change ("go").

**Goal**: Farfield follows the common rules: `CLAUDE.md` on the common template, one file per ADR with an index, a journal and `docs/STATUS.md` in place of the daily log, and one `check` command with the file size ratchet, run by CI.

**Approach**: two pull requests, since the ratchet script lives in the shared CI workflows repository.

1. In the shared CI workflows repository: the `ratchet` command, run with `uvx` (file size ratchet, duplicate ADR numbers).
2. Here, one branch, these commits in order:
   1. The ADRs split into `docs/adr/NNN-title.md` with the index, by a script, no word changed.
   2. `CLAUDE.md` on the template, and its stale merge method corrected (rebase, not squash).
   3. `docs/journal/`, `docs/STATUS.md`, and the ADR that amends ADR-015. The daily logs stay as an archive.
   4. The `check` command (the `core` tests, the ratchet, the ADR numbers), the baseline of the files over 600 lines, and CI running it.
   5. Durable rules promoted from Claude's memory of the project, after the user sorted them.

**Test level**: none reaches documentation. The split is proven by its script: the files joined back give the original text. The ratchet has unit and integration tests in its own repository; here, a listed file made one line longer must fail `check`, and the pull request's CI run must show `check` green.

**Risks**:

- The index wants a status per decision. No decision says it was superseded as a whole; the later ones amend parts. The index marks "amended by" from what each decision states in its opening lines, and nothing more.
- A branch that adds a decision to `docs/DECISIONS.md` while this one is open conflicts at its rebase. The user closed his other sessions first.
- Promoting memory needs the user's call, rule by rule.

**Decided with the plan**: a new worktree (`process-migration`) rather than the stale one of the session that wrote the rules; `check` as a Gradle task at the root, so one command runs on Windows and in CI.

## Found

- `docs/DECISIONS.md`: 6,013 lines, 184 decisions numbered 1 to 184 with no gap, headings all of one shape (`## ADR-NNN — title`). Outside the daily logs, five tracked files cited it. One citation stays: the analysis names the file of that name in the Neo-Voxy repository.
- No decision says it was superseded as a whole. 70 are amended by a later one that says so in its opening lines ("Amends ADR-023", "Replaces ADR-091's hold rule").
- Two decisions are separated by one blank line, or by two in 21 places.
- The repository allows rebase merges only; `CLAUDE.md` and ADR-015 said it squash-merges.
- 19 source files over 600 lines, from `LodRenderer.java` (5,614) to `MipBuilder.java` (616).
- The shared CI workflow already took a `checks` command run after the build, with uv set up.
- Gradle's `check` could not be the project's check: it runs in every project, so it would compile every Minecraft version's node.

## Done

- The shared CI workflows repository: the `ratchet` command (`sizes`, `adr`), its tests and a workflow that runs them on Linux and Windows. Pull request 15 of that repository.
- `docs/adr/`: 184 files and the index, written by a script (`5322abc`). File names come from the title's first clause, cut at a word under 60 characters. `docs/DECISIONS.md` is removed.
- `CLAUDE.md` on the common template, `docs/STATUS.md`, ADR-185, and the skills that named the progress log (`8989aef`). The plan had the template and the journal in two commits; they went in one, since the template's "Departures" section describes the journal.
- The check: `projectCheck` at the end of `stonecutter.gradle`, `ratchet-baseline.txt`, the `checks` line of `build.yml`, ADR-186 (`80a172b`).
- After the review of this branch: `updateFileSizes`, so the baseline is lowered over the same files as the check, and the wording it found stale.
- Step 5, the rules promoted from Claude's memory of the project, sorted by the user ("go mémoire"). To `CLAUDE.md`: other mods as concepts only, the check for another session's game before a launch, client timings at the worst case, two jars compared back to back. To the dev client skill: the ask before every launch (the skill still held the grant the user withdrew on 2026-11-18), the `tail -f` left by a dev server, a new run dir's `options.txt`. To the hole triage skill: a detector checked on the user's annotated frames. To the plan: G.4, the preview in other dimensions, deferred. Of the 32 memory entries, 7 were already written in the rules or a skill and are deleted; 9 are deleted once this branch is on `main`; 2 are deleted on the user's ruling (a call for bold architecture changes, from before the mod had users: "on ne se limitera pas si besoin mais ce n'est plus un mot d'ordre"; a preview study he no longer needs); 14 stay (the machine's, private pointers).
- No hard wrap (the user, on reading the split files: "pourquoi recouper tout court ?", then "on ne réécrit pas les adr, on les formate"). The 186 decisions, the index, this journal and `docs/STATUS.md` are one line per paragraph and per list item, unwrapped by a script; ADR-185 holds the rule. Tables, code blocks and headings are untouched. 6,271 lines before, 2,166 after. Then, at his request ("déplie tout"), `CLAUDE.md`, `README.md`, the plans, the analyses and the other docs, 20 files more: 5,798 lines before, 2,967 after. The 39 archived daily logs keep their wrap.
- The ratchet's pull request merged on 2026-12-02 (tag `v1.0.19` of the shared repository): the pin in `stonecutter.gradle` moved from the pull request's head to that tag's commit.

## Verified

- The split changes no word: the script joined the 184 files back into the original text, byte for byte (sha256 `6ce48ae2...15dc2` on both sides), putting back each heading's level and the blank lines the original had between two decisions.
- The index links and the decision files are the same set (184 at the split).
- No line of the old `CLAUDE.md` is lost by accident: the lines gone are its Conventions section, the "read first" line and two section titles, each replaced on purpose.
- `gradlew projectCheck --no-daemon` on Windows, clean: `ratchet adr: 186 decisions in docs\adr, no number used twice`, `ratchet sizes: 327 files checked, 19 over 600 lines, none grew`, `:core:test`, `BUILD SUCCESSFUL`.
- The check fails when it must. Three violations planted, then removed: a listed file one line longer (`MipBuilder.java: grew from 616 to 617 lines`), a new file of 601 lines (`over the threshold of 600`), a second file numbered 185 (`number 185 is used by 185-planted.md, 185-the-common-process-rules.md`). `BUILD FAILED`.
- The ratchet's own tests: 43 passed, on Linux and Windows in its pull request's CI. Each was seen failing once: 40 written before the code, 3 by a planted bug.
- `gradlew updateFileSizes` on the clean tree: `19 entries before, 19 after`, the baseline unchanged.
- The check on Linux, in pull request 16's CI run, after the build: `ratchet adr: 186 decisions in docs/adr, no number used twice`, `ratchet sizes: 327 files checked, 19 over 600 lines, none grew`, `BUILD SUCCESSFUL in 11s`. The whole job took 3 min 52 s.
- The ratchet's diff was reviewed by an agent that had the diff and the rules only. Its three defects are fixed (an empty match, a path listed twice, an I/O error exiting 1).
- The unwrap changes no word: for each of the 189 files of the first pass and the 20 of the second, the Markdown renders to the same HTML before and after (white space compared loosely outside code blocks, exactly inside), the words are the same in the same order, and unwrapping twice changes nothing more. No text line is left following another without a blank line between them, in any tracked Markdown file outside the archive and the skills.
- This branch was reviewed the same way. Fixed: no task lowered the baseline over the check's own files, stale wording in `CLAUDE.md`, ADR-185, the wrap-up skill and two docs. The ratchet's pin, on an unmerged commit at the review, moved once it was merged.

## Not verified

- No test level reaches the documentation: the split's proof and the link check stand in.

## Not done

- The nine memory entries promoted here are deleted from Claude's memory only once this branch is on `main`: until then a session on `main` reads the rules from there.

## Tried and ruled out

- A status reviewed by hand for each decision: 184 texts to judge, and none superseded as a whole. The index's "amended by" is generated, from opening lines only.
- A stub left at `docs/DECISIONS.md`: nothing tracked links to it any more.
- A threshold option on the ratchet: no project departs from 600 lines today.
- Rewriting this branch's first check commits (`80a172b` and the one after) so that they pin the merged commit too: they name the head of the ratchet's pull request, which is on no branch of the shared repository any more. It needed a force push for commits nobody will build the check from.
