---
name: farfield-branch-and-pr
description: Use when starting a Farfield branch, worktree or PR merge.
category: workflow
---

# Farfield branch, worktree and PR

Before creating a worktree, run `git worktree list` and `git log --oneline main..<branch>`. Reuse an existing worktree only when it is clean and its branch is on `main`; otherwise create a new one named after the subject. A worktree that is behind `main` with no commits of its own is stale: do not build on it.

Merge method: the repository allows rebase merge only. Check with `gh api repos/JordanOlivet/farfield --jq '{squash: .allow_squash_merge, rebase: .allow_rebase_merge, merge: .allow_merge_commit}'`. The commits of a PR stay on `main`; never squash (ADR-185).

Dev-run worktrees need `local.properties` copied in (gitignored, not carried by the worktree). A new worktree also has no run dir (`neoforge/run` is absent until a dev run creates it), and `runClient` then copies the fresh `dev/` test world, which has no LOD store. To reuse the world the user explored (with its LOD store), copy `<main checkout>/neoforge/run/saves/farfield-test` into the worktree's run dir before the launch, and delete its `session.lock` (a stale lock blocks the world).

Roadmap IDs are taken on `main` by whichever session lands first, so an ID picked from an open branch is stale by the time its PR rebases. Before adding a `docs/ROADMAP.md` line, `git pull` and take the next free ID after the highest one on `main` and on every open PR (`gh pr list --state open`, then the `docs/ROADMAP.md` lines of each PR's branch), since an open PR reserves its IDs before it lands. Check this again before any rebase that renumbers; when a PR's ID is already taken on `main`, renumber the PR's lines (and its plan links) to the next free IDs and push with the force the rebase needs, after the user's yes. A renumbered ID also changes everywhere it is cited: the commit subjects (reword the last commit with `git commit --amend -m`, or `reword` in the rebase), the PR title and body, and the journal's text. Grep the branch for the old ID after the rebase, the same way as the old hashes.

ADR numbers follow the same race. When a new ADR lands on `main` while open PRs already hold the numbers next to it, take the next free number past those reserved ones and say so in the commit body (ADR-194 was written with 192 and 193 left to the PRs that hold them, so neither renumbered). The `checkAdrNumbers` check fails only on a duplicate, so a gap is allowed.

A refactoring commit that two open branches both need (R-20 and R-21 shared the `PreviewDimension` extraction) is carried identically on both, so the second rebase drops its copy. Check the ids with `git patch-id --stable` before merging the second. The second branch's rebase then also conflicts on the shared `docs/ROADMAP.md` and `docs/STATUS.md` lines: resolve each one by the state that subject has in its own verification, and re-check the PR text, which still cites the extraction as shared.

Rebasing a branch onto a `main` that moved again: when two open PRs each add a `docs/ROADMAP.md` line next to each other, the second rebase conflicts on that block. In a rebase `ours` is the new base (`main`) and `theirs` is the commit being replayed. Resolve the block by writing `main`'s lines first, then the branch's own line, so the IDs stay in order (R-27 before R-28), and check the result has no conflict marker. After any rebase onto a `main` that gained a merge, run the check on every rebased commit again, and after the push wait for CI: a PR's CI can fail on code that another merged PR changed in the same method, even when the rebase itself was clean.

From a worktree, "pousse" pushes its branch, never `main`. The main checkout is for reading and small doc commits only.

- The first push of a new worktree branch needs `git push -u origin <branch>`. A plain `rtk git push` fails with "has no upstream branch", and inside a `&&` chain it leaves the commit local only: check `git log origin/<branch> -1` after the push.
- A worktree branch whose upstream names another branch refuses every push: "The upstream branch of your current branch does not match the name of your current branch". Fix it with `git branch --set-upstream-to=origin/<branch>`, then push with `git push origin HEAD:<branch>` and check `git log origin/<branch> -1`. Never push `HEAD` to `main` from a worktree to get around it.
- A rebase rewrites every SHA. Before the push, grep the journal, the ADRs and the PR body for the old short hashes and write the new ones: a hash left at its old value cites a commit that is no longer on the branch.
- When `main` has extracted the same code the branch extracted, keep one class (main's, with its cap or fix), move the branch's test cases into it, and keep the branch's first commit behavior-neutral against `main`.
- After a rebase merge the branch's SHAs are not on `main`, so `git merge-base --is-ancestor <branch> origin/main` exits 1 even when its content landed. Before `git branch -D <branch>`, confirm the content instead: `git diff --quiet origin/main <branch> -- . ':!<journal of the subject>'` must exit 0 (only the journal may differ, since its lines go to `main` on their own commit).
- Merge order between open PRs: a PR whose proof does not depend on another open PR's behavior merges first, without waiting for it. A PR that the user is asked to wait for, because its visual proof needs the other one, is told so with the reason. A `CONFLICTING` PR is rebased by its own session before anyone plans around it; waiting on it only postpones the rebase of the PRs behind it. On 2026-12-11 the user asked whether PR #28 should wait for #30 and #31 (both `CONFLICTING`): #28's proof was a refused command and a log line, so it merged without them.
- After the PR is merged: `git worktree remove .claude/worktrees/<name>`, `git branch -D <branch>`, delete the remote branch if it still exists, then `git fetch --prune`. Check `git worktree list` shows only the main checkout.
