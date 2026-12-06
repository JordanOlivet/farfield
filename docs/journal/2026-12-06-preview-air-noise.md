# No preview in a dimension whose noise fills with air (R-21)

A player reported unwanted generation in a modded dimension and asked for a list of dimensions where Farfield does nothing (R-20). The dimension is Zoni's Void Dimension (CurseForge project 1247540, NeoForge 1.21.1 and Forge 1.20.1).

## Found

- Read from both jars (`void_dimension-1.0-neoforge-1.21.1.jar`, `void_dimension-1.1-forge-1.20.1.jar`): the dimension `void_dimension:void_dimension` uses `minecraft:noise` with an End islands density (`end_islands`, `end/sloped_cheese`), one biome (`the_void`), and `default_block` and `default_fluid` both `minecraft:air`. Its dimension type has no ceiling.
- Where the density is solid the game lays the default block, air, so every real chunk is empty; the surface rules never run on air either.
- `PreviewDimension.open` accepted it (a noise generator, no ceiling), and the preview drew solid terrain wherever the density was positive: End-like islands at the horizon that the world never has, and the CPU they cost. That is most likely what the player saw.

## Done

- The extraction of `PreviewDimension` out of `NoisePreview` is carried here as the same commit as on `feat/dimension-exclude` (R-20), since `NoisePreview` is above the size threshold: whichever branch merges second drops it at its rebase.
- `PreviewDimension.open` refuses a noise generator whose default block is air, and logs `Noise preview of <dim>: not built (its noise lays air where its terrain would be)`. The rule is general: no code names the mod.
- Review (an agent without this session's context): no bug. Such a dimension is not always wholly empty (ore veins where enabled, the fluid picker's lava deep down, features and structures still run), but the preview's solid terrain would be wrong in every case, so it is refused all the same; the log line says "lays air where its terrain would be" rather than "stays empty". The noise preview skill names the new refusal. An unused import the extraction script carried into `PreviewDimension` is gone, from the extraction commit of both branches, so the two stay the same patch.

## Verified

- `projectCheck` on each of the two commits (BUILD SUCCESSFUL), and `build` of every loader and Minecraft version on the tip.
- The bug, seen on the NeoForge 1.21.1 dev server without the fix (the `feat/dimension-exclude` branch, the mod's jar in the run dir's `mods`, the log lists `Void Dimension 1.0 (void_dimension)`): `farfield pregen start 0 0 256 void_dimension:void_dimension` logged `Noise preview of void_dimension:void_dimension: building the terrain not generated yet`, then tiles of level 3 and up.
- The fix, on the same dev server with this branch and the same command: `Noise preview of void_dimension:void_dimension: not built (its noise lays air where its terrain would be)`, and no tile.

## Not verified

- No unit test: the condition reads Minecraft's `BlockState`, which `core` cannot reach; the dev server's log above stands in for it.
- The Overworld's preview after the fix was not opened in that run (no player, `preview_spawn_radius=0`); its default block is stone, so the new condition does not apply to it.
- The player's own install: their answer is awaited.
