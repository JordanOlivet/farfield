# ADR-185 — The common process rules: one file per decision, a journal, a status file

Status: accepted, 2026-12-02. Amends ADR-015 (where the decisions and the log live, the merge method).

- **Context**: on 2026-12-02 the user settled rules common to all his projects (process, code quality, tests, project memory), kept in his Claude setup, with Farfield as their pilot. Here, `docs/DECISIONS.md` had reached 6,013 lines for 184 decisions and `CLAUDE.md` asked every session to read it. Parallel branches all appended to its end and to the day's progress log, so each rebase conflicted there, and a branch had to look at every other one before taking a number (2026-11-22: `main` at 172, an open branch holding 173 to 175). ADR-015 also says the repository squash-merges, while it allows rebase merges only.
- **Decision**:
  - One file per decision, `docs/adr/NNN-title.md`, and an index, `docs/adr/README.md`, with one line per decision and its status. A decision file is never rewritten: a new decision amends or supersedes it, and the index marks the old one. A branch takes the next free number; the one merged second renumbers its own at the rebase.
  - An ADR is for a structuring decision: architecture, a contract or a format, a dependency, a rule to follow, or a rejected alternative someone will propose again. A bug's diagnosis, a tuning or the detail of a fix goes in the journal.
  - A journal, `docs/journal/YYYY-MM-DD-subject.md`, one file per subject, written by the branch that does the work: the plan when there is one, what was found, done, verified and not verified, what was tried and ruled out.
  - `docs/STATUS.md` holds the current state and the prioritized next steps, nothing else. The pull request that changes them rewrites it.
  - The daily logs of `docs/progress/` end on 2026-12-02 and stay as an archive.
  - A change reaches `main` by a pull request merged by rebase: its commits stay on `main`, extraction commits first, each one building.
  - `CLAUDE.md` follows the common template: what this is, commands, test levels, hot paths, architecture, departures from the global rules, gotchas.
  - The decisions, the journal and the status file are not hard-wrapped: one line per paragraph and per list item. A wrap at a fixed width makes a one-word change touch every line after it, and no reader needs it. The decisions written before were wrapped at about 78 characters; they were unwrapped, which formats them and rewrites none.
- **Rejected**: converting the 39 daily logs into journal files (nobody needs them in another shape); a status reviewed by hand for each of the 184 decisions (none says it was superseded as a whole: the index marks "amended by" from the relation a decision states in its opening lines).
- **Not done**: the check command with the file size ratchet is ADR-186; a formatter and static analysis come after it.
- **Checked**: the script that split `docs/DECISIONS.md` joined the 184 files back into the original text, byte for byte (only a decision's heading level and the blank lines between two decisions differ); the index links and the files are the same set. A second script then unwrapped the 186 decisions, the index, the journal and the status file: each file renders to the same HTML before and after, and holds the same words in the same order.
