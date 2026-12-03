---
name: farfield-session-wrapup
description: Use when closing Farfield work, or asked what's left next.
category: workflow
---

# Farfield session wrap-up

Close a work block in this order, and only when the user asked for a change:

1. Tick a plan item `[x]` only for what was verified. A user verdict on a pack ("nickel") counts; quote it in the journal. A reply such as "c'est good, enchaine" approves a report, not a pack result: it does not tick an item that still waits for a test in the pack. Write the scope left out into the item itself, or mark it `[-]` with the reason.
2. Complete the subject's journal file, `docs/journal/YYYY-MM-DD-subject.md` (ADR-185: one file per subject, written by the branch that does the work; its date is the day the subject started): what was found, done, verified and not verified, with the commits' short hashes. A commit cannot contain its own hash: write it after the commit, in the same wrap-up's next commit or in the next wrap-up. Never push the literal text `(this commit)`. Then rewrite `docs/STATUS.md` when the state or the next steps changed: it holds the current state and the prioritized next steps, nothing else. The daily logs of `docs/progress/` are an archive: never add to them.
3. Stage with `git add -A`, then check `git diff --cached --name-only` for machine-local files: `local.properties`, anything under `runs/`, `.claude/**/.ledger.jsonl`, `.claude/**/.sidecar.json`. Unstage any hit (`git reset -q -- <path>`) before committing. Before the commit, when skill files are staged, scan them for private details (host names, `/home/` or `C:/Users/` paths, e-mail addresses): the repository is public (ADR-066). Before any push of a branch, also scan the added lines of `git diff <base>..HEAD` and the PR body file for those details, the user's username and the names of other mods' code or classes (the repository takes concepts only); save the diff to the scratchpad and grep it with `grep -c -i -E` on the `^+` lines. A non-zero count stops the push until it is explained. Keep the world seed out of docs and commits too, and any value read from a save's `level.dat` (a seed rebuilds the server's map): write "read from the server's level.dat", then grep the staged diff for the seed before committing. A skill that names a machine or a server goes in `.gitignore` (ADR-042) and stays on this PC. Tell the user it will not reach another PC. Then commit with the Co-Authored-By trailer, push, then state one next action the user can take.
4. Push target: from a worktree, "pousse" pushes the worktree's branch. From a worktree, never touch `origin/main` unless the user names main; a branch push from the worktree is the default. The main checkout pushes `main` for doc commits only: a roadmap line set to "in progress" when a subject starts (the global `roadmap` skill, "Start a subject"), and the planning of the roadmap. If a push to main already happened by mistake, say so and ask before reverting it: a force push to main is the user's call.
5. Memory: a memory entry is deleted only once its rule is on `main`. Before deleting it, assert the rule's key phrase in the file that now holds it, with a script that fails on a missing phrase; then remove the entry's line from `MEMORY.md` and its file in the same run. An entry the user rules out is deleted at once, without promotion.

Stage with `git add -A` even for a revert or a deleted file. Never combine `-a` with a pathspec: `git commit -am msg -- <path>` exits 128 (`with -a does not make sense`) and breaks the `&&` chain. Stage first, then `git commit -m msg` with no `-a`. Under `rtk`, `rtk git commit -F <file>` is refused (`error: unexpected argument '-F' found`): for a multi-line message file, run plain `git commit -q -F <file>` and keep `rtk` for status and log. An explicit path to a deleted file fails the whole `git add`, and a commit chained after it with `;` still runs on whatever was staged. Chain add, commit and push with `&&`, and read `git show --stat HEAD` before pushing: the message must match the stat. A branch with no upstream yet needs `rtk git push -u origin <branch>`; a plain push stops with "has no upstream branch".

A reverted or rejected decision is a new decision too: write an ADR that says so. Do not edit the file of the ADR it reverses; mark it in the index (`docs/adr/README.md`).

A question turn ("est-il possible", "dis-moi ce que t'en penses", "tu en penses quoi") gets an answer only. Do not commit, push, or write the journal in that turn. Record the open question as a next step in the next real wrap-up, or wait for the go-ahead.

New decisions are a new file `docs/adr/NNN-title.md` and its line in the index, `docs/adr/README.md`, where the decisions it amends or supersedes are marked; never rewrite an existing file. Before writing the number, take the number after the highest ADR on `origin/main` and on every other open branch (`git fetch`, then `git ls-tree --name-only <branch> docs/adr/` for each branch of `git branch -a`): a parallel branch may already hold the next ones, and the check (`projectCheck`) fails when two files share a number. On 2026-11-22 `main` ended at ADR-172 while an unmerged branch held 173 to 175, so the water and ice branch took ADR-176. A constant or bound the block chose (a protocol version, a timing, a window's limits) is a decision: before the commit, write its ADR, or write in the journal why it is not one.

## What's left or next on the plan

Answer from the open items of `docs/plans/milestone-*.md`, never from memory of the session.

1. List the open items with `grep -nE '^\s*- \[( |~)\]'` on the current milestone file, then read each item's Done and Remains sub-bullets: the headline alone hides what the user still has to check.
   When the user asks you to do what you can alone (for example "fais tout ce que tu peux faire seul, même parmi les points que tu m'attribues"), run every item you can test without him first (dev clients, a custom dev modpack with mods you download and check by sha512), then list only what stays his, with what ran and its result. Do not hand him the whole list as is.
2. Group them, at most 5 per group: (a) waiting on the user's own test, no code; (b) code work; (c) deferred by the user, quoting his words.
3. Per item: one line, a time estimate in minutes or hours, and the first concrete action. Never repeat an earlier promise from memory: grep the plan, the journal and the archived progress logs for what the user quotes; if it is absent, say so and estimate from the code.
4. Most important first. End with one line: `Prochaine action : réponds « go N ».`
5. Never tick `[x]` in the answer. Tick only what was verified, when the work is committed.

Reply in French.
