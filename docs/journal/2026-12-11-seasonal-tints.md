# The LODs' biome tints follow a seasons mod (R-24)

A player asked for compatibility with Ecliptic Seasons, a seasons mod: its weather effects did not look right with Farfield. Ecliptic Seasons is BSD-3 for its code; what follows describes what it does, not its code.

## Found

- Read from its sources (branch `neoforge-1.21.x`, 2026-11-26) and its jar 0.15.6.0.1 (Modrinth, sha512 checked): it changes the season's look on the client in three ways. It swaps the game's grass and foliage color resolvers for ones that read the current solar term (and blend towards the last one as the term goes by, in steps of a tenth of a game day, about two minutes). It lays a fake snow over the terrain in winter by swapping block models, without real snow blocks. It tints the sky, water and fog colors. Its falling rain and snow are the game's own, near the player. An experimental rain fog (`FoggyWeather`, off by default) draws a screen pass from a copy of the main depth taken at the weather stage, where the LODs' depth is not.
- It has an integration for Distant Horizons: the snow and the seasonal tints go into that mod's LOD colors, and its LODs reload when the season changes. Nothing of the kind for Farfield.
- Dev client, NeoForge 1.21.1, the main checkout's build, Ecliptic Seasons alone beside Farfield, the forest at -925, 170, 1390 of `farfield-test`, a term set with `eclipticseasons solar setTerm`: the LODs kept the join's season (spring) through summer, autumn and winter, while the game's terrain turned yellow, then white. After a resource reload (`reload`) the LODs took the winter's tints, but no snow. Falling snow and the darker sky of rain showed over the LODs as they should.
- Cause of the tints: `BiomeTints` read each biome's tint once, then only again on a new level, a resource reload or a new tint kind. The resolvers are those Ecliptic Seasons installed (the table is built after the mod's client setup), so a read at the right time gives the season's colors.

## Done

- `refactor(render)`: the tint table (its rebuild on a reset or new slots, the white of unused kinds) moved from `BiomeTints` to `core`'s `TintTable`, with unit tests. No behavior change.
- `fix(render)`: `TintTable` reads every tint again once a period (one second, from `BiomeTints`) and reports `CHANGED` when one differs; `BiomeTints` returns that as a change, so `LodRenderer` uploads the table and blends the resident sections again, as it did after a rebuild. A change logs `Biome tints changed with the same biomes (a mod's colors, such as its season): N biomes read again in X us`. Nothing names the mod: any mod whose resolvers change with time is followed.
- The snow is a separate subject, left to the user (it needs Ecliptic Seasons' snow map, from its side or ours).

## Verified

- `projectCheck` on each commit (BUILD SUCCESSFUL). `TintTableTest`: 5 tests; `tintsThatChangeWithTheSameBiomesAreReadAgainAfterThePeriod` was seen failing with the old behavior planted (no read after the build: `expected CHANGED, was NONE` at line 66), then passing once it was removed.
- Dev client, NeoForge 1.21.1, this branch, Ecliptic Seasons 0.15.6.0.1, the same spot and terms: within a second of each term set, the log said `Biome tints changed with the same biomes ...: 54 biomes read again in 142 us` (summer), `44 us` (autumn), `49 us` (winter). The captures show the LODs in autumn's yellow and winter's olive, matching the game's terrain at their edge, with no reload.
- Cost on the frame: a read of 54 biomes takes 44 to 142 us, once a second; between reads, one clock comparison per frame. Not measured as an A/B of two jars.

## Not verified

- The snow on the LODs: not part of this subject.
- Leaves whose block color reads the season without going through a resolver (Ecliptic Seasons replaces the spruce and birch leaf colors that way): such a color is most likely taken once, when Farfield builds the block state's look, and would keep that season. Not checked.
- Fabric and the other Minecraft versions: `BiomeTints` has no versioned code, but the mod was run on NeoForge 1.21.1 only.
- The player's own install.
