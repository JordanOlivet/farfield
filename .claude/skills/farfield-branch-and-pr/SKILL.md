---
name: farfield-branch-and-pr
description: Use when starting a Farfield branch, worktree or PR merge.
category: workflow
---

# Farfield branch, worktree and PR

Before creating a worktree, run `git worktree list` and `git log --oneline main..<branch>`. Reuse an existing worktree only when it is clean and its branch is on `main`; otherwise create a new one named after the subject. A worktree that is behind `main` with no commits of its own is stale: do not build on it.

Merge method: the repository allows rebase merge only. Check with `gh api repos/JordanOlivet/farfield --jq '{squash: .allow_squash_merge, rebase: .allow_rebase_merge, merge: .allow_merge_commit}'`. The commits of a PR stay on `main`; never squash (ADR-185).

Dev-run worktrees need `local.properties` copied in (gitignored, not carried by the worktree).

A refactoring commit that two open branches both need (R-20 and R-21 shared the `PreviewDimension` extraction) is carried identically on both, so the second rebase drops its copy. Check the ids with `git patch-id --stable` before merging the second. The second branch's rebase then also conflicts on the shared `docs/ROADMAP.md` and `docs/STATUS.md` lines: resolve each one by the state that subject has in its own verification, and re-check the PR text, which still cites the extraction as shared.

From a worktree, "pousse" pushes its branch, never `main`. The main checkout is for reading and small doc commits only.

- The first push of a new worktree branch needs `git push -u origin <branch>`. A plain `rtk git push` fails with "has no upstream branch", and inside a `&&` chain it leaves the commit local only: check `git log origin/<branch> -1` after the push.
- After the PR is merged: `git worktree remove .claude/worktrees/<name>`, `git branch -D <branch>`, delete the remote branch if it still exists, then `git fetch --prune`. Check `git worktree list` shows only the main checkout.
