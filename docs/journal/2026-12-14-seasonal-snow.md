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

## Done

What changed from the plan: the API's version stays 1, as `FarfieldApi` bumps it on incompatible changes only and ADR-181 set the precedent of an addition; the table is the core `TintTable` with one kind (no `SnowTable`), the packing and the fallback's search are `SnowCover`, the provider or guess choice `SnowSource`, both in `core`; the snow table is bound and its uniform set only once snow is on.

- `refactor(render)`: `TintBuffers` takes `LodRenderer`'s biome tints buffer, its upload, binding and the `u_biomeBlend` uniform (looked up per program), so the snow needs no line in `LodRenderer` (5,403 lines to 5,395, its ratchet entry lowered). No behavior change; the check and the build of every version passed on that commit.
- `feat(render)`: `SnowProvider` and `FarfieldClientApi.provideSnow` (API), `SnowCover` (core), `SeasonSnow` (common), `TintBuffers` uploading and binding the snow table, `snow.glsl` and its rule in `lod.frag`. ADR-195; `docs/api/client-api.md` gains "A seasons mod's snow".
- Logs: `LOD snow guessed from the game's precipitation ...` or `LOD snow from <mod>'s snow provider ...` once, `LOD snow changed: N biome slots read again in N us` with the performance logs.

## Review

An agent without this context reviewed the diff; the refactor was found faithful. Fixed:

- The snow table took binding 9, which the shader pack and Distant Horizons paths use for their block ids, and the snow code was compiled into the pack's programs: under a shader pack with a seasons mod, most tops would have turned white. The table moved to binding 11 and the code is left out of the pack's programs.
- An entry not written yet (a new buffer is cleared, an out-of-range read gives 0) decoded as a snow line at the bottom of the world: snow everywhere. 0 now means no snow (`zeroMeansNoSnow`).
- Seabeds and ground under canopies took snow; only faces in full sky light do now, as the mod snows a column's top only.
- The provider or guess choice moved to `core` (`SnowSource`, 4 tests), a provider's linkage error falls back too, the provider and its mod are set together and a null provider is refused, and without a seasons mod nothing is bound or set; the change line needs the performance logs.

Left, with the reason:

- Any mod's own grass or foliage resolver turns the guess on, a seasons mod or not: the guess then whitens what the game's own world generation snows too (ADR-195).
- `TintBuffers` looks its two uniform locations up per program in a map, each frame, where `LodRenderer` read a field: a hash lookup per program; moving it back would grow `LodRenderer`.
- On coarse levels a partial cover is drawn per block of the face's position: a provider's partial cover may shimmer far away; the guess gives 0 or 100.

Two shader faults showed only in game, as the shaders compile at the client's start: `#include` followed by a comment, which `GlProgram` inlines only bare (`LOD rendering disabled: shader setup failed`), and `packed`, a GLSL reserved word. Both fixed before the runs below.

## Verified

- `.\gradlew.bat projectCheck`: BUILD SUCCESSFUL on each commit; `.\gradlew.bat build --no-daemon`: BUILD SUCCESSFUL (every version and loader, `Biome#getPrecipitationAt`'s two signatures).
- `SnowCoverTest` (6) and `SnowSourceTest` (4): each seen failing on a planted bug (the sea test skipped, the halving returning the low bound, the clamps removed, the line unpacked without its offset, the zero entry, the provider asked for the fallback slot, a linkage error not caught, the failure flag not reset, the guess replaced by none, the cover and line swapped).
- In game, NeoForge 1.21.1 dev client with Ecliptic Seasons 0.15.6.0.1 (commit `1d683681`), in the user's world, 0 error lines:
  - The guess: `LOD snow guessed from the game's precipitation`; in autumn the LODs keep their colors, in winter (`heavy_snow`) their tops turn white, the forests speckled through their canopies, the near vanilla terrain unchanged; `LOD snow changed: 54 biome slots read again in 183 us` at the term set.
  - The API, with a test mod in the scratchpad (never committed) that reads Ecliptic Seasons' own snow depth and snow line by reflection and gives them through `provideSnow`: `LOD snow from snowbridge's snow provider`; the LODs white in winter, before and after 150 s of snowfall.
- ADR-194, at the worst case (3840x2019, `window height 2019` in each log, `fov:0.0`, render distance 32, `fog_distance=33554432`), without the mod, `main` `378743c2` against the branch `1d683681` alternated back to back from 14:59 to 15:15, the other sessions holding everything:

  | Run | Render thread us | GPU us | Longest LOD frame us |
  |---|---|---|---|
  | `main` | 429 | 3821 | 11450 |
  | branch | 450 | 3834 | 17245 |
  | `main` | 444 | 3834 | 1984 |
  | branch | 444 | 3832 | 31104 |

  The means agree within 11 us on the render thread and 6 us on the GPU: the test is met. With the mod, the branch's two winter runs read 3,757 and 3,787 us on the GPU, the snow on. The baseline the user asked for before the change, on `main` at 13:01 after the PC's upgrade, read 2,208 to 2,256 us on the GPU, against 3,774 for `main` at 12:18 and 3,821 to 3,834 at 14:59: that window was the outlier, its cause not found (the other sessions ran nothing; the user may have watched a video at some point); the back-to-back pair above is the comparison.

## Not verified

- Ecliptic Seasons' near terrain stayed green in these runs while the LODs turned white, with the guess and with the mod's own values alike: at the edge of the game's terrain the two differ. The mod's near snow comes from its per-chunk data, which may need time or chunk updates to follow the term set by command; whether they meet in a real winter was not seen.
- The longest LOD frame without the mod: one frame per window, 17,245 and 31,104 us on the branch against 11,450 and 1,984 on `main`; the change adds a flag read there, so one run per side does not separate it from noise.
- With the mod, a back-to-back `main` against branch pair: not run; the branch's winter runs sit at `main`'s level without the mod.
- Other versions (1.20.1, 1.21.11, 26.x): compiled, not run. A shader pack (the snow is left out there by design), the production jar, the player's install.

## After the merge: the other versions and a longer winter

2026-12-14, dev clients from `main` `ffc062cf` (R-24, R-32 and R-33 merged), minimized, Ecliptic Seasons beside Farfield, at 2560, 140, -2880 facing south (the birch forest about 300 blocks away, on LOD levels), the term set to summer, autumn, then `heavy_snow`; visual checks, the machine shared with the other sessions in turn:

| Version | Ecliptic Seasons | Lines in the log | Autumn, LOD birches | Winter, LOD tops | Error lines |
|---|---|---|---|---|---|
| NeoForge 26.1.2 | 0.15.6.1 | tints, leaves and snow followed; `19 block colors changed` at each term | red-brown | snow | 0 |
| NeoForge 26.2 | 0.15.6.1 (without its `logoFile` key) | the same | red-brown | snow | 0 |
| NeoForge 26.3 | 0.15.6.1 | the same | red-brown | snow | 0 |
| Forge 1.20.1 | 0.15.6, a new world of the same seed | the same (17, 12 and 24 colors changed) | red-brown | snow | 0 |

On Forge 1.20.1 the game's own terrain stays green through the terms, as in R-24: the mod's, not Farfield's.

A longer winter, NeoForge 1.21.1 in the user's world, with the test bridge giving Ecliptic Seasons' own values through `provideSnow` (`LOD snow from snowbridge's snow provider`): `heavy_snow`, snowfall for 8 minutes, captures every 2 minutes. The LODs stay white throughout; the game's terrain near the camera stays green all along, under falling snow, and after it. With the dev world's day cycle stopped (`doDaylightCycle false`), the mod's own near snow did not build up in 8 minutes; whether it meets the LODs in a winter played with the day cycle on stays unverified, and the edge between them shows until then.

The same winter with the day cycle on (`doDaylightCycle true`), at the user's request: `heavy_snow`, snowfall for 6 minutes, then three game days advanced (`time add 24000` three times), the test bridge giving the mod's own values. The LODs stay white throughout; the game's terrain near the camera (a grass hill, a sand beach) takes no snow after the three days either, and a view from 110 blocks up with the LODs off shows the snowy island ahead to be all LOD. In this world and place, Ecliptic Seasons' near snow did not come with a winter played this way, while its own far-terrain values say snow: the edge between the two stays. Where the user saw the mod's thick snow on the near terrain (the snowy taiga at 3050, -170, a cold biome) was not checked against the LODs here.

The snowy taiga at 3050, -170, where the user saw the mod's thick snow on the near terrain, with the test bridge (the mod's own values), `heavy_snow`, then `summer_solstice`: in the cold biomes (snowy plains, snowy taiga) the game's terrain and the LODs are both white and meet without an edge, the game's snow being real blocks there. In the temperate taiga beside them the LODs carry the mod's far snow while the game's spruce forest near the camera has none: the edge shows, as at the birch forest. Right after the term is set to summer, the LOD taiga keeps its speckles of snow: the mod's snow depth, which Farfield reads, melts over time and not at the term's change.

The user's decision, 2026-12-14 ("on laisse"): the LODs keep showing the mod's own far-terrain snow in the temperate biomes, the edge with its near terrain included; nothing to change on Farfield's side.

