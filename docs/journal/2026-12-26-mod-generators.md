# The preview on a mod's own generator (R-39)

Plan: `docs/plans/mod-generators.md`. Asked in issue #43 for Archipelago World.

## Reproduced (2026-12-26)

NeoForge 1.21.1 dev server, Farfield at `9e5a6bfd`, Archipelago World 1.1.4 (the file is named 1.0.0), its world type, seed 42, no player, the spawn pregeneration off. Measured by `/farfield spike heights` and `/farfield spike surface`; not looked at in a client.

- The preview's heights against the generator's `getBaseHeight`, samples every 4 blocks, by the search the tiles use: at 0, 0, 529 of 795 checked samples off by more than 8 blocks, 22.4 blocks on average, 131 at worst; at 2800, 0, 403 of 931, 10.3 on average, 88 at worst. The checked samples are those where the preview's three searches differ and one in 64 of the others, so these shares are not those of the whole tile.
- `0 village structure sets`: the mod's villages are not seen by the preview, as the plan says.
- The ground, 4 x 4 chunks around 200, 0: on the real heights, the surface rules alone give the right top block in 100 % of their columns and 97.3 % of the cells. At that place the mod's own `buildSurface` changes almost nothing the preview shows. Step B is measured in more biomes before it is built.
- The preview's search takes 16 to 18 us a sample there.

## Ruled out on the way

- A first run sent no valid command: the script that feeds the server split its lines on a character the expected pattern also held. Nothing was measured in it.

## Not verified

- The sky mode (A.5, A.6): not run.
- That `getBaseHeight` matches the chunks the mod really generates: read in its code, not compared yet.
