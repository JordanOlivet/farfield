---
name: farfield-dead-code-removal
description: Use when removing unused Farfield fields, params or locals.
category: refactoring
---

# Farfield dead code removal

Prove a place is dead in every Minecraft version before removing it: a list taken at one version (1.21.1) is only a candidate, never proof.

- Collect the list with `UnusedVariable` turned on as a warning, through an init script over the main, test and benchmark sources of every version that runs Error Prone (all but 1.20.1). The build fails on it in `api`, `core` and the 1.21.1 nodes only (ADR-203), so dead code of the other versions shows only in that list; the script is in `docs/journal/2026-12-31-dead-code.md`.
- For each candidate, search the tracked sources for a reader: Stonecutter branches (`//? if`), the versioned folders `src/versioned/<mc>/`, 1.20.1 code, mixins, and the loader projects. A field unread in one version may be read in another.
- Keep what some version reads. Keep the parameters of mixin-injected methods when they repeat the game method's own, and parameters a test's shape depends on.
- Check each removed initializer or call for a side effect before removing it. A plain read is safe to drop; a call that registers or allocates (an id lookup, a registry add) changes behavior, so name it in the commit message.
- Split the work: one refactor commit that changes no behavior, then the behavior change if any. Run `projectCheck` and compile every version (`compileJava` on the `common`, `fabric`, `neoforge` and `forge` nodes) before the commit.
- Unused imports go too, but Error Prone does not report them; find them by hand.
- The R-14 pass (2026-12-31) removed 18 elements and kept the rest; the reasoning for each kept element is in the journal of that subject, `docs/journal/2026-12-31-dead-code.md`.
