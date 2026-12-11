# The surface rules found past another mod's accessors

A player asked on the CurseForge page (2026-12-06) for compatibility with "Antarchy dimensions". Antarchy (CurseForge and Modrinth, All Rights Reserved; NeoForge and Fabric for 1.21.1, 26.1 and 26.3, Forge for 1.20.1) adds three dimensions. The check of the mod beside Farfield found two defects of Farfield's own, fixed on their own branches: this one, and the pregeneration tasks of a dimension without preview (`2026-12-08-pregen-waits-without-preview.md`).

## Found

The mod's 2.5.2 jars were read for their data only, and run as they are in dev runs (NeoForge 1.21.1, its six required mods beside it).

- Its dimensions: `antarchy:elythia` has a noise generator and no ceiling (640 blocks high from -64, a sea at 100, its own density function types and biome source); `antarchy:thoraxis` (512 high from -256, the Nether's effects) and `antarchy:cavaryn` (208 high from 0) have a ceiling.
- Dev server, 2026-12-07: both mods load, no error from Farfield. The three dimensions get their real LODs (`LOD store of antarchy:thoraxis (server) closed: 376 chunks ingested`, 174 for Cavaryn, 170 for Elythia). The preview is built in Elythia; Thoraxis and Cavaryn log `not built (no noise generator, or a ceiling)`.
- Dev client, 2026-12-08, one run: in Elythia the preview draws to the horizon (304 sections drawn, no open hole 20 s after the teleport, 0.25 ms a frame on the render thread). In Thoraxis and Cavaryn 28 to 45 sections are drawn and 2,888 of the 2,920 chunk columns within 32 chunks hold nothing: only what was visited has LODs, as in the Nether. That is most likely what the player reports, and it is the preview under a ceiling (issue #3), not this subject.
- **The defect of this subject.** With Antarchy loaded, every dimension, the Overworld included, logged `Noise preview: the surface rules cannot be evaluated column by column (context updates false false, badlands true); the stand-in chunks lay the ground`, and Elythia `the coarse tiles' ground is guessed`. Antarchy declares invokers of the surface rules context's two updates; Mixin adds a method of the same shape to that class for each, so the lookup by shape (ADR-134) found two of each and gave up. Any mod that declares such an invoker does the same.
- What tells an added method: Mixin leaves the accessor's own annotation on the method it generates, and its merge mark on every method it merges, both kept at run time (read in the Mixin jars of the Gradle cache, Fabric's fork 0.15 to 0.17 and 0.8.5). The synthetic flag does not: the recent versions set it on static accessors only.
- Elythia's heights (`farfield spike heights`, two places): 0.25 % and 1.2 % of the level-0 samples are more than 8 blocks off the generator's height, against 0.4 % in the Overworld of the same run; a wrong sample is further off there (up to 200 blocks). No pit shows in the 854 x 480 captures. Left as it is.
- Elythia's coarse tiles cost 4 to 5 s of heights a quarter around its origin (0.15 to 0.6 ms a sample from level 2 up, 0.02 ms in the Overworld), 0.65 s around 5000, -3000. The cost is in the mod's own density functions. Not looked at.

## Done

- Extraction, no behavior changed: the three loops of `SurfaceColumns.resolve` go through `OwnMethods.only` in `core`, the one method of a shape, none when two have it.
- The fix: when several methods have the shape, `OwnMethods.only` keeps the one that carries no annotation of Mixin's. A single match is kept whatever it carries, so a vanilla method another mod overwrites is still found.
- 26.3 is not concerned: its `SurfaceColumns` finds these members by name.

## Review

An agent without this session's context read the diff: no bug.

- Fixed: two cases the tests left open (two added methods and none of the class's own; an annotation that is not Mixin's), added and seen failing.
- Known and left: a vanilla update that one mod overwrites while another declares its invoker gives two annotated methods and none without, so the lookup gives none and the stand-in chunks lay the ground, with the warning, as before this change.
- Left: the warning does not tell "none found" from "several found". It names which member is missing, which was enough to find this.

## Verified

- `projectCheck` on each of the three commits (BUILD SUCCESSFUL); `OwnMethodsTest` 7 tests, 0 failures.
- Each new test seen failing: `methodsMixinAddedForOtherModsAreSetAside` failed on the extraction alone (`NullPointerException`, the lookup gave none), before the fix. The six others by a planted bug each, put back after: a single added method no longer kept, several of a shape giving the last one, the shape test inverted, none giving the first method, any annotation counting as Mixin's, no method of the class's own giving the last match.
- NeoForge 1.21.1 dev server with Antarchy 2.5.2 and its six required mods, this branch: `Noise preview of minecraft:overworld: the surface rules run column by column (ADR-134)`, the same line for `antarchy:elythia`, and no `cannot be evaluated column by column` line (`main` with the same mods logged one).
- Fabric 1.21.1 dev server with the Fabric jars of the same mods (and MidnightLib, which one of them needs): the same two lines, no warning. Its 93 `ERROR` lines are the game's `No data fixer registered for <entity>`, one per entity of the mods, not Farfield's.
- Same world, same commands, `main` then this branch back to back, then `main` without the mods (`farfield spike tile`, then `farfield spike coarse <level>` at the same place, which compares a coarse tile's tops with the level-0 tile there):

| Place | `main` with Antarchy | this branch with Antarchy | `main` without Antarchy |
|---|---|---|---|
| Elythia, 5000, -3000, level 3: tops matching level 0 | 12.1 % | 96.5 % | (no Elythia) |
| Elythia, level 6 (4 cells) | 0 % | 100 % | |
| Overworld, 3000, 3000, level 3 | 50.0 % | 83.2 % | 83.2 % |
| Elythia, a level-3 quarter | 754 ms (rules 34 ms) | 1,261 ms (rules 567 ms) | |
| Overworld, a level-3 quarter | 122 ms (rules 8 ms) | 208 ms (rules 62 ms) | 254 ms (rules 90 ms) |

- The level-0 tiles are the same on both sides (3,340 and 21,965 feature columns): their ground comes from the stand-in chunks either way, and the tile spike reports `against the stand-in chunks 0 of 4624 cells differ` for the column by column rules.
- Cost: the coarse tiles cost what they cost without the mod, since the rules now run where they had fallen back to a guess. In Elythia a coarse quarter takes about half a second more, all of it in the mod's own surface rules. One run per side: the times are single readings, not a measure.
- A first run of this branch went to the worktree's own run dir, another world: its figures are left out.
- The other versions, 2026-12-10, each on a new world of the dev seed, with `farfield pregen start 0 0 512 antarchy:elythia` and the spawn's own task running for a minute:
  - NeoForge 26.1.2 dev server with Antarchy 2.5.2's 26.1 jar and its six required mods, `main` then this branch back to back: `main` logged `the surface rules cannot be evaluated column by column (context updates false false, badlands true)` and `the coarse tiles' ground is guessed` for the Overworld and Elythia; this branch logged `Noise preview of minecraft:overworld: the surface rules run column by column (ADR-134)` and neither warning. Elythia built none of its 68 tiles around its origin in that minute, so it logged no line of either kind.
  - Forge 1.20.1: the dev run does not start with Antarchy's dependencies (Pehkui's screen mixins and Integrated API's accessors fail to apply on the dev run's remapped game), so a Forge 47.4.29 production server ran instead, with Antarchy 2.5.2's Forge jar, its seven required mods, and the Forge jar of `main`, then of this branch. `main` logged the same three warnings within 30 s of the start; this branch logged none of them over 95 s and 34 coarse tiles of the spawn's task, whose ground is the surface rules run column by column. The positive line is logged by the first level-0 tile, which the coarse-first order had not reached yet.
  - NeoForge 26.2 dev server, without Antarchy, which has no 26.2 build: `Noise preview of minecraft:overworld: the surface rules run column by column (ADR-134)`. The context's update of 26.2 takes four ints, the one the lookup of this branch looks for there.
- NeoForge 1.21.1 dev client with Antarchy, 2026-12-10, on a copy of the client save of the 2026-12-08 run with every `preview` folder removed, so this branch built the tiles again: `Noise preview of antarchy:elythia: the surface rules run column by column (ADR-134)` 24 s after entering Elythia, no warning; at 5000, 230, -3000, 304 sections drawn, as on 2026-12-08, 0.22 ms a frame on the render thread. The capture facing north is the 2026-12-08 one but for a few trees on the horizon: at 854 x 480 the coarse tiles are too far to judge their ground by eye, which the spike figures above do.
- The versions left, 2026-12-11, this branch, a dev server each:
  - Fabric 26.1.2 with Antarchy 2.5.2's Fabric 26.1 jar and its seven required mods (MidnightLib among them), a new world of the dev seed, an Elythia pregeneration and the spawn's own task running for a minute: `Noise preview of minecraft:overworld: the surface rules run column by column (ADR-134)`, no `cannot be evaluated` line, no `is guessed` line, no mixin failure. Elythia logged no line of either kind, as on NeoForge 26.1.2.
  - NeoForge 1.21.11, Fabric 1.21.11 and NeoForge 26.3, without Antarchy: the same line for the Overworld, with a pregeneration of 27 tiles around 9000, -7000.
  - Fabric 1.20.1, Fabric 26.2 and Fabric 26.3, without Antarchy, the three pairs this branch had not run on: the same line, the same pregeneration, no error of Farfield's.
- Antarchy on 26.3, 2026-12-11. The lines above said the mod has no 26.3 build: it has one per loader (Modrinth lists Forge 1.20.1, NeoForge and Fabric 1.21.1, 26.1 and 26.3). Dev servers with Antarchy 2.5.2's 26.3 jar and its required mods (six on NeoForge, seven on Fabric), a new world, an Elythia pregeneration and the spawn's own task running for a minute; NeoForge then Fabric, each on the pregeneration fix's branch, which does not hold this fix, then on this branch, back to back:
  - all four logged `Noise preview of minecraft:overworld: the surface rules run column by column (ADR-134)`, no `cannot be evaluated` line, no `is guessed` line, no mixin failure; Elythia built 10 coarse quarters in its minute and logged no line of either kind;
  - so on 26.3 the mod's accessors never hid these members, which are found by name there: the fix changes nothing on 26.3, and the runs show it breaks nothing.
- After the merge, 2026-12-11:
  - `main` before this fix (5c4ff9a), Fabric 26.1.2 dev server with Antarchy 2.5.2's Fabric 26.1 jar and its seven required mods, the same procedure as this branch's run above: `the surface rules cannot be evaluated column by column` once, and `the coarse tiles' ground is guessed, the surface rules cannot run column by column` for the Overworld and for Elythia. This branch's run logged none of them: the A/B holds on Fabric 26.1.2 too.
  - Fabric production servers with the jars built from the tip of the pregeneration fix's branch, which holds this fix (Fabric Loader 0.19.5, the newest Fabric API of each version, a new world of the dev seed): 1.20.1 and 1.21.11 without the mod, 1.21.1 with Antarchy 2.5.2 and its seven required mods. Each logged `Noise preview of minecraft:overworld: the surface rules run column by column (ADR-134)`, no `cannot be evaluated` or `is guessed` line, no mixin failure, no error of Farfield's; on 1.21.1 Elythia built 13 coarse quarters in a minute. A production Fabric server runs the game under intermediary names, not the dev run's: the lookup by shape finds the members there as well.
  - NeoForge 1.21.1 dev clients with Antarchy 2.5.2, back to back: `main` before this fix (5c4ff9a), then the pregeneration fix's tip, which holds it. Each on a new world of the dev seed, the LOD distance at 16,384, looking straight down on Elythia at 5000, -3000 from y 3,000 and from y 8,000, where the debug level colors show levels 5 and 6, tiles that hold the ground only. `main` logged the two warnings, the fix the positive line for the Overworld and Elythia. The far ground differs on 7.6 % and 8.7 % of the pixels: on `main`, lakes ringed with wide sand and blocky patches of one color; with the fix, thin pale winding lines and stone shores, laid by the mod's own surface rules. The capture shows that the fix changes what a player sees; whether that ground is the game's is the spike figures' measure above (96.5 % of a level-3 tile's tops against 12.1 %): no real chunk is in view at that height. A first pair, with a minimized window forced to 2560 x 1350, gave nearly black frames; the pair kept is at the default 854 x 480.

## Not verified

- With the mod on 1.21.11, 26.2 and Fabric 1.20.1: it has no build for them, so they ran without it.
- The built jars on NeoForge and on 26.x: their runs above are dev runs. NeoForge runs the game under Mojang's names in production as in dev, and 26.x is not obfuscated, so the names do not change there; the jars as shipped, with the mod, are R-29.3's test before the tag.
- The player's own pack, and whether its report was about Elythia's far ground at all: most likely it was the two dimensions with a ceiling (issue #3), which this does not change. Their answer is awaited.
