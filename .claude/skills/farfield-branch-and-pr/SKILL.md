---
name: farfield-branch-and-pr
description: Use when starting a Farfield branch, worktree or PR merge.
category: workflow
---

# Farfield branch, worktree and PR

Before creating a worktree, run `git worktree list` and `git log --oneline main..<branch>`. Reuse an existing worktree only when it is clean and its branch is on `main`; otherwise create a new one named after the subject. A worktree that is behind `main` with no commits of its own is stale: do not build on it.

Merge method: the repository allows rebase merge only. Check with `gh api repos/JordanOlivet/farfield --jq '{squash: .allow_squash_merge, rebase: .allow_rebase_merge, merge: .allow_merge_commit}'`. The commits of a PR stay on `main`; never squash (ADR-185).

Dev-run worktrees need `local.properties` copied in (gitignored, not carried by the worktree).

From a worktree, "pousse" pushes its branch, never `main`. The main checkout is for reading and small doc commits only.
