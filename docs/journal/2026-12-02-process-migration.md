# 2026-12-02: the common process rules, applied to Farfield

Branch `chore/process-migration`. Farfield is the pilot of the rules every project of the
user follows from now on (process, code quality, tests, project memory). They live in his
Claude setup; this file records what their application changes here.

## Plan

Validated by the user before any change ("go").

**Goal**: Farfield follows the common rules: `CLAUDE.md` on the common template, one file per
ADR with an index, a journal and `docs/STATUS.md` in place of the daily log, and one `check`
command with the file size ratchet, run by CI.

**Approach**: two pull requests, since the ratchet script lives in the shared CI workflows
repository.

1. In the shared CI workflows repository: the `ratchet` command, run with `uvx` (file size
   ratchet, duplicate ADR numbers).
2. Here, one branch, these commits in order:
   1. The ADRs split into `docs/adr/NNN-title.md` with the index, by a script, no word changed.
   2. `CLAUDE.md` on the template, and its stale merge method corrected (rebase, not squash).
   3. `docs/journal/`, `docs/STATUS.md`, and the ADR that amends ADR-015. The daily logs stay
      as an archive.
   4. The `check` command (the `core` tests, the ratchet, the ADR numbers), the baseline of
      the files over 600 lines, and CI running it.
   5. Durable rules promoted from Claude's memory of the project, after the user sorted them.

**Test level**: none reaches documentation. The split is proven by its script: the files
joined back give the original text. The ratchet has unit and integration tests in its own
repository; here, a listed file made one line longer must fail `check`, and the pull
request's CI run must show `check` green.

**Risks**:

- The index wants a status per decision. No decision says it was superseded as a whole; the
  later ones amend parts. The index marks "amended by" from what each decision states in its
  opening lines, and nothing more.
- A branch that adds a decision to `docs/DECISIONS.md` while this one is open conflicts at
  its rebase. The user closed his other sessions first.
- Promoting memory needs the user's call, rule by rule.

**Decided with the plan**: a new worktree (`process-migration`) rather than the stale one of
the session that wrote the rules; `check` as a Gradle task at the root, so one command runs
on Windows and in CI.
