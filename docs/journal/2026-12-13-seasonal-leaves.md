# R-32: the LODs' leaves follow the colors a seasons mod moves without a biome

## Plan

Goal: the birch and spruce leaves of the LODs change with Ecliptic Seasons' seasons, as the near terrain does. The user's own test of R-24 on 2026-12-13 found that they keep the season of their first bake (`2026-12-11-seasonal-tints.md`, "After the merge").

Cause, read from Ecliptic Seasons' jar (0.15.6.0.1, NeoForge 1.21.1; concepts only): the mod does not register a block color of its own for those leaves, it changes the result of the game's own birch and spruce block colors from inside them, by season and position, and asks no biome resolver. R-24 follows a resolver whose class is outside the game's; these colors are neither. Farfield bakes a constant block color into the look's texture and mean color once (`MaterialColors`), and the looks cache keeps it across restarts.

Approach, validated by the user ("vas-y R-32"):

- While a mod's tints are followed (R-24's `BiomeTints.following`, ADR-194), look at each block state of the world once and follow those whose block color, at tint index 0, asks no resolver; read their colors again every second.
- A look whose color changed is baked again in place, within the frame's budget for looks, before the new ones; its id stays built, so the mesher neither waits nor meshes again. It is not put into the looks cache: a cached look baked in another season is baked again at the first read after a start.
- Without a seasons mod, the frame adds one boolean read.

Test levels: unit (`FollowedColors` in `core`: the period, the first read, changed ids only), then a dev client with Ecliptic Seasons through the seasons, the LOD leaves captured with the level colors to tell them from the game's terrain. Risks: `MaterialColors` was above the file size threshold, so its looks' scheduling and cache go to `MaterialLooks` first, in a commit of its own; a world's first follow looks at every block state, bounded to 512 per frame.

## Done

- `refactor(render)`: `MaterialLooks` takes the looks' scheduling, the looks cache and the arrays the mesher reads; `MaterialColors` keeps the bake (1,006 lines to 751, its ratchet entry lowered). No behavior change; the check and the build of every version passed on that commit.
- `fix(render)`: `FollowedColors` (core), `ConstantTints` (common), and `MaterialLooks` bakes again the looks whose color moved. Logs: `LOD looks follow the block colors a mod may change without a biome ...` once, and `LOD looks: N block colors changed (a mod's, such as its season), baked again` at each change (first reads not logged since the review).

## Review

An agent without this context reviewed the two commits. The refactor commit was found faithful. Fixed in a third commit:

- A followed look not built yet was marked read at its first read: built later from the looks cache, it kept the cached season until its color moved again. `FollowedColors` now leaves an id that is not ready (its look not built) unread, and gives it at the first read after it is built (`anIdNotReadyStaysUnreadUntilItIs`).
- A second's read ran in one frame, and any mod's resolver turns the following on, so a large pack's constant colors could weigh on one frame each second. A read is now spread over frames, 128 colors a frame, and block states are looked at 256 a frame (`aReadIsSpreadOverCallsBySlices`).
- Every first read logged an info line, a line a second while exploring. Only real changes are logged now.
- A look baked again keeps the tinted flag its resident meshes were made with; `version` moves only when a new look is built.

Left as they are:

- A look baked again adds its tiles to the atlas (deduplicated by bytes); the old ones go only at a reset. Bounded by the atlas' 65,534 tiles; Ecliptic Seasons' colors repeat each year.
- A resolver's color that a mod changes from inside the game's resolver is baked as a constant and not followed: not this subject (R-24's "Not verified").
- `MaterialLooks`' queue has no unit test: it needs the game's classes; the dev client covers it.

## Verified

- `.\gradlew.bat projectCheck`: BUILD SUCCESSFUL after each commit; `.\gradlew.bat build --no-daemon`: BUILD SUCCESSFUL after each commit.
- `FollowedColorsTest`, 5 tests: each seen failing on a planted bug (the dedup removed, the period ignored, the first read skipped, every color reported as changed), then passing.
- `FollowedColorsTest`, 7 tests after the review: the two new ones seen failing on planted bugs (an id read while not ready, the slice ignored; the growth past 16 ids also failed the slice test when its array copy was removed).
- In game, NeoForge 1.21.1 dev client with Ecliptic Seasons 0.15.6.0.1, in a copy of the user's world of the test (`farfield-test` after their flight), a fresh run dir with no looks cache, at 2560, 140, -2880 facing south over the birch forest about 300 blocks away (the level colors show it on the 4- and 8-block levels, all LODs):
  - Run 1 (`527d8de3`): the follow line, then at each term set `LOD looks: 45 block colors changed (a mod's, such as its season), baked again` with the tint change line; the LOD birch forest green in summer, red-brown in autumn, olive in winter. 0 error lines.
  - Run 2, a restart in winter: its looks taken from the cache baked in summer by run 1; the LOD forest olive at once, as in run 1's winter capture. 0 error lines.

- ADR-194, at the worst case (3840x2019 window, `window height 2019` in each log, `fov:0.0`, render distance 32, `fog_distance=33554432`), one run each back to back on one machine left to this series by the other sessions, the branch `527d8de3` against `main` `a018d46a`, at -925, 170, 1390; the means of the `LOD renderer:` lines of the 120 s window, and with the mod of the 60 s after a term set:

  | Run | Window | Render thread us | GPU us | Longest LOD frame us | `colors` us per frame |
  |---|---|---|---|---|---|
  | branch, no mod | 120 s | 440 | 3769 | 6473 | 0.0 |
  | `main`, no mod | 120 s | 445 | 3774 | 1788 | 0.0 |
  | branch, Ecliptic | 120 s | 441 | 3893 | 4588 | 1.0 |
  | `main`, Ecliptic | 120 s | 473 | 3982 | 2021 | 1.0 |
  | branch, Ecliptic | after a term set | 472 | 4011 | 5890 | 1.5 |
  | `main`, Ecliptic | after a term set | 486 | 3984 | 4570 | 1.2 |

  Without the mod the means agree within 5 us on the render thread and 5 us on the GPU: the ADR's test is met. The longest LOD frame is one frame per window; the branch's without the mod (6,473 us) cannot come from this change, which adds one boolean read there, so one run per side does not separate it from noise. With the mod the means do not rise; the term set baked 56 looks again (`LOD looks: 56 block colors changed`), and its window's longest frame reads 5,890 us against 4,570 for `main`. A first run of the four, at the 854x480 window the new run dir fell back to (its options lacked the override keys), was discarded.
- The no-mod runs logged 4,811 error lines, all `Encountered unknown or non-serializable data attachment eclipticseasons:...`: the world copy holds Ecliptic Seasons' chunk data; not Farfield's.

## Not verified
- Other versions: only NeoForge 1.21.1 ran. The 26.x path asks the block's tint source instead (Stonecutter), compiled by the build but not run with the mod.
- The production jar and the player's own install.
- The atlas growth over a long session with many season changes (tiles baked again stay until a reset): bounded, not measured.
- The longest LOD frame after a term set with the mod, one run per side: a re-bake of 56 looks within the looks' budget; whether 5,890 against 4,570 us is the change or noise would need more runs.

## After the merge

2026-12-14, from `main` `ffc062cf`: the LOD birches turn red-brown in autumn on NeoForge 26.1.2, 26.2, 26.3 and Forge 1.20.1 too, the 26.x tint source path included; the runs are in `2026-12-14-seasonal-snow.md`, "After the merge".

