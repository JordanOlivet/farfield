# R-33: a seasons mod's snow on the LODs

## Plan

Goal: the LODs whiten with a seasons mod's snow, as the game's terrain does. The user's test of R-24 on 2026-12-13 found Ecliptic Seasons' thick snow on the near terrain and none on the LODs (`2026-12-11-seasonal-tints.md`, "After the merge").

How Ecliptic Seasons draws it, read from its jar (0.15.6.0.1, NeoForge 1.21.1; concepts only): the snow is not in the chunks; the mod swaps the top of the blocks when the game draws them, from data it keeps per chunk. For far terrain (its Distant Horizons integration) it decides per column with two values per biome and none per chunk: a top block is snowy when it is above the biome's snow line, or when the biome's snow depth now (0 to 100, rising while it snows and melting after) is above a draw fixed per block position (0 to 99). It also changes each biome's precipitation in the game: snow while the season's term may snow there, whether it snows now or not.

Choice of the user, 2026-12-14: the exact data through Farfield's API, which the mod would call, with a fallback from the game's precipitation while no mod provides it.

### Approach

1. **One rule in the shader.** A top face of an opaque material (coverage 1: ground, stone, leaves; not water or glass) is drawn as snow when its world height is at or above its biome's snow line, or when its biome's snow cover is above a hash of its block position (0 to 99). The biome is the column's surface biome (`columnBiome`, per 4x4 voxels), so quads without a biome of their own (stone, sand, birch leaves) take it too. The snow's color is a constant near vanilla's snow top, lit as the face.
2. **A table per biome slot**, beside the tints: the cover (0 to 100) and the snow line (a block height, or none). `SnowTable` in `core` (pure, unit tested): built from a source, read again once a second, a change uploads it. Its buffer is bound only while snow is on; a uniform says whether it is.
3. **Two sources for the table:**
   - **The API** (`FarfieldClientApi`, API version 2): a mod registers a provider once; Farfield asks it, on the render thread once a second, the cover and the snow line of each biome by its id (`minecraft:plains`). The `api` module imports no Minecraft class, so biomes are named by their id. A provider replaces the fallback at once.
   - **The fallback**, while no provider is registered and a mod's tints are followed (R-24, ADR-194): per biome, the game's precipitation at sea level; snow gives a cover of 100. The snow line is the lowest height where the precipitation turns to snow, found by halving between sea level and the world's top (vanilla's mountains, a seasons mod's cold biomes). A biome that never snows has neither.
4. **Without a seasons mod**: no source runs, the uniform is off, the shader adds one comparison of a uniform per top-face fragment (ADR-194).

### What is left out

- Frozen water: Ecliptic Seasons also turns water to ice in winter on far terrain. A subject of its own if wanted.
- Snow under a shader pack (Iris) and in the Distant Horizons bridge: the LODs' own shader only.
- The near terrain's per-chunk exceptions of the mod (shelters, its snow remover): far terrain has none.

### Test levels

- Unit: `SnowTable` (build, read again once a second, unchanged reads upload nothing, the packing) and the fallback's snow line search (`core`, seen failing first).
- The API: a test mod in the scratchpad, never committed, that registers a provider reading Ecliptic Seasons' two values; the same view with it and with the fallback.
- Dev client, NeoForge 1.21.1 with Ecliptic Seasons: autumn, winter (fallback), winter (test mod), spring, captured with the level colors; then without the mod.
- ADR-194: `LOD renderer:` lines at the worst case, `main` against the branch, without the mod and with it.

### Risks

- A contract: a new API call and version 2 (`docs/api/client-api.md`, an ADR). Old consumers keep working.
- The fragment shader's hot path: a branch on top faces; measured.
- The fallback whitens a whole biome for the whole snowy term, where the mod's own snow builds up over days: near the game's terrain the two can differ until the mod provides its data.
- A provider that throws or is slow is the other mod's code on Farfield's render thread: caught, logged once, the fallback used.
