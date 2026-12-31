---
name: farfield-class-extraction-split
description: Use when splitting a big Java class into role classes.
category: refactoring
---

# Farfield class split by role

Split one role per class, one class per commit, with no behavior change. Every commit compiles on all six Minecraft versions before the next one starts.

1. Write the plan first (journal "Plan": goal, approach, test level, risks). The test level is usually none new: the renderer needs a game and a GPU.
2. Move members as they are. Collaborators arrive by constructor under the same field name, so the moved code reads as before.
3. Keep the outer class's static entry points, its frame order and its world switch. Mixins and commands keep calling the same methods.
4. Per commit: `projectCheck`, then `:common:<mc>:compileJava` for 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3. Compile a before-split base in a detached worktree to compare.
5. Prove no line changed with a script: every old code line must appear in the new files, and only renames or collaborator calls may differ. For the pixels, a base-versus-split A/B needs a same-code reference first: two games of the same code differed by up to 14 % in one corner where the generated ground differed, so one pair of captures proves nothing. Run the same-code pair before reading any base-versus-split difference, and check all six nodes before each extraction commit, not after it (a 26.3 compile failed on an extraction committed too early).
6. Review before the PR with two agents that lack the author's context, one per half of the split. Fix what they find, then run `updateFileSizes` once the outer class is under 600 lines.
7. Hot path: no capturing lambda or method reference created per frame. Hold it in a final field.
8. Sweep comments, javadoc and shaders for the old class name after each move (`git grep` the name).

Traps met in the renderer split: see `references/split-traps.md`.
