# No pregeneration where no preview is built

Found while checking the Antarchy mod beside Farfield (`2026-12-08-surface-rules-past-mixin-accessors.md`, on its own branch): two of its dimensions have a ceiling, so no preview is built there, as in the Nether.

## Found

- Dev server, 2026-12-07: `farfield pregen start 0 0 2048 antarchy:thoraxis` answered `Preview pregeneration 2: 144 tiles within 2048 blocks of 0, 0 in antarchy:thoraxis.`, while the preview logged `Noise preview of antarchy:thoraxis: not built (no noise generator, or a ceiling)`. Two minutes later `pregen list` still said `2: running, 2048 blocks around 0, 0 in antarchy:thoraxis, 0 of 144 tiles`. The Nether does the same.
- Such a task never ends. It counts as running, and a running task keeps a dedicated server of 1.21.11 and later from pausing when empty (ADR-172): read from `LodServer.keepsServerAwake` and `PreviewPregen.running`, not run.
- A dedicated server adds the spawn's task by itself (`preview_spawn_radius`). In an Overworld without preview (a superflat world: no noise generator) it added it all the same, so no operator's command is needed to get a task that waits for ever.
- Only a dimension listed in `dimension_exclude` was handled: the command refused it and its saved tasks waited (R-20).

## Done

- Extraction, no behavior changed: `PreviewDimension.refusal` gives the reason a dimension gets no preview (listed in `dimension_exclude`; no noise generator, or a ceiling; a world that wraps around, since the rebase on Exotic Worlds, R-23; a noise that lays air), and `open` logs it, the same lines as before.
- `/farfield pregen start` and `/farfield pregen spawn` answer a failure with that reason: `No preview is built in <dimension> (<reason>): nothing to pregenerate there.`
- A dedicated server adds no spawn task when its Overworld gets no preview, and logs `Noise preview pregen spawn: not added, no preview is built in minecraft:overworld (<reason>)`.
- A saved task of such a dimension waits, as one of a listed dimension did: it keeps its state, does not count as running, and says why in the start's log (`Noise preview pregen <id>: waiting, no preview is built in <dimension> (<reason>)`) and in `pregen list`. So does a task whose dimension the world no longer has (a mod removed): `waiting, the world has no dimension <id>`. The reason of a dimension is read once a session; a dimension not found is looked for again, since a mod may add one while the server runs.

## Review

An agent without this session's context read the first two commits.

- Fixed, its main finding: refusing the command did not reach the tasks already saved, the spawn's own in a superflat Overworld first, which no operator started and no one would think to cancel. The third commit makes them wait. The log line of the spawn's task not added no longer contradicts a saved one: it is logged only when none is open.
- Fixed: the javadoc of `PreviewPregen.open` and of `refusal`, the condition written twice in `open`.
- Left: `excludedOrFail` stays before the new refusal in the two commands, for its fuller reply (it names `farfield-server.properties`); `/farfield import` uses it too.
- Left: the listing (`docs/listing/description.md`) says nothing of the refusal; the reply says it where it happens.
- Checked by the reviewer and found fine: the extraction changes no behavior; `PreviewPregen.open` runs on the first preview update of a server tick, when the levels and their generators are loaded; the spikes already answer `no preview in <dimension>`.

## Verified

- `projectCheck` on each of the three commits (BUILD SUCCESSFUL).
- NeoForge 1.21.1 dev server on the test world, commands on its console, 2026-12-08:
  - `farfield pregen start 0 0 256 minecraft:the_nether` answered `No preview is built in minecraft:the_nether (no noise generator, or a ceiling): nothing to pregenerate there.`, and `pregen list` showed no task for it.
  - A dimension with a preview is still taken: `farfield pregen start 3000 3000 256` answered `Preview pregeneration 1: 22 tiles within 256 blocks of 3000, 3000 in minecraft:overworld.` and stood at `13 of 22 tiles` five seconds later; the End's gave `Preview pregeneration 2: 64 tiles within 256 blocks of 0, 0 in minecraft:the_end.`
  - The spawn's own task was added as before: `Noise preview pregen spawn: 373 tiles within 4096 blocks of 48, 32 in minecraft:overworld, running`.
- The same server on a new superflat world (`level-type=minecraft\:flat`), with two running tasks written by hand into its `farfield-pregen.txt`, one in the Nether and one in a dimension the world does not have:
  - at start, `Noise preview pregen spawn: not added, no preview is built in minecraft:overworld (no noise generator, or a ceiling)`, `Noise preview pregen 7: waiting, no preview is built in minecraft:the_nether (no noise generator, or a ceiling)` and `Noise preview pregen 8: waiting, the world has no dimension gonemod:nowhere`;
  - `farfield pregen spawn` and `farfield pregen spawn 512` answered `No preview is built in minecraft:overworld (no noise generator, or a ceiling): nothing to pregenerate there.`;
  - `pregen list` showed `7: waiting: no preview is built in minecraft:the_nether (no noise generator, or a ceiling), 256 blocks around 0, 0 in minecraft:the_nether, 0 of 64 tiles` and the same for `8`, and no spawn task.
- The pause of an empty server, NeoForge 1.21.11 dev server, 2026-12-10, back to back: a new world of the dev seed, `preview_spawn_radius=0`, `dimension_exclude=minecraft:the_end`, and two running tasks written into its `farfield-pregen.txt`, one in the Nether and one in the End, no player:
  - before (the other fix's branch, whose pregeneration is `main`'s): `Noise preview pregen 7: 64 tiles within 256 blocks of 0, 0 in minecraft:the_nether, running`, then `the server keeps running while empty until the pregeneration ends`, and no `pausing` line in the 2 min 40 s that followed;
  - after (this branch): `Noise preview pregen 7: waiting, no preview is built in minecraft:the_nether (no noise generator, or a ceiling)`, `Noise preview pregen 8: waiting, no preview is built in minecraft:the_end (listed in dimension_exclude)`, then the game's `Server empty for 60 seconds, pausing` one minute later. The paused server still answered `pregen list` (both tasks `waiting: ...`) and `stop`.
- NeoForge 1.21.1 dev client, single player on the test world, 2026-12-11, the commands sent as the player (Rehearsal), with two running tasks written into the save's `farfield-pregen.txt` beforehand, one in the Nether and one in a dimension the world does not have:
  - at the world's opening, `Noise preview pregen 7: waiting, no preview is built in minecraft:the_nether (no noise generator, or a ceiling)` and `Noise preview pregen 8: waiting, the world has no dimension gonemod:nowhere`;
  - from the Overworld, `farfield pregen start 0 0 256 minecraft:the_nether` answered in the chat `No preview is built in minecraft:the_nether (no noise generator, or a ceiling): nothing to pregenerate there.`; standing in the Nether, `farfield pregen start 0 0 256` answered the same;
  - the Overworld's was taken and ended: `Preview pregeneration 1: 22 tiles within 256 blocks of 3000, 3000 in minecraft:overworld`, then `Noise preview pregen 1: done, 22 tiles within 256 blocks of 3000, 3000 in 0.2 min`;
  - `pregen list`, three times, showed `7: waiting: no preview is built in minecraft:the_nether (no noise generator, or a ceiling), 256 blocks around 0, 0 in minecraft:the_nether, 0 of 64 tiles` and `8: waiting: the world has no dimension gonemod:nowhere`, beside task 1 (`16 of 22 tiles`, then `done`); after the game closed, the save's file still held 7 and 8 as `running`.
- The other loaders and versions, 2026-12-11, a vanilla dev server each, one after the other, with two running tasks written into the world's `farfield-pregen.txt` beforehand (the Nether's, and one of a dimension the world does not have): Forge 1.20.1, Fabric 1.20.1, Fabric 1.21.1, then NeoForge and Fabric on 1.21.11, 26.1.2, 26.2 and 26.3, eleven runs. Each one:
  - logged at start `Noise preview pregen 7: waiting, no preview is built in minecraft:the_nether (no noise generator, or a ceiling)` and `Noise preview pregen 8: waiting, the world has no dimension gonemod:nowhere`;
  - answered `farfield pregen start 0 0 256 minecraft:the_nether` with `No preview is built in minecraft:the_nether (no noise generator, or a ceiling): nothing to pregenerate there.`;
  - took the Overworld's (`Preview pregeneration 1: 22 tiles within 256 blocks of 3000, 3000 in minecraft:overworld.`, 13 to 17 tiles built ten seconds later) and listed 7 and 8 as `waiting: ...`;
  - logged no error of Farfield's.
- Antarchy's own dimensions, 2026-12-11: NeoForge 1.21.1 dev server with Antarchy 2.5.2 and its six required mods, a new world, a running task of `antarchy:thoraxis` saved beforehand. At start, `Noise preview pregen 7: waiting, no preview is built in antarchy:thoraxis (no noise generator, or a ceiling)`; `pregen start 0 0 2048` was refused with that reason for `antarchy:thoraxis` and for `antarchy:cavaryn`; Elythia's was taken (`Preview pregeneration 1: 68 tiles within 512 blocks of 0, 0 in antarchy:elythia.`).
- A world that wraps around, 2026-12-11: Fabric 1.21.1 dev server with Exotic Worlds 1.5.5 (Fabric Loader 0.20.1), a new `torus_small` world, a running task of the Overworld saved beforehand:
  - at start, `Noise preview pregen spawn: not added, no preview is built in minecraft:overworld (the world wraps around, torus, X from -512 over 1024 blocks, Z from -512 over 1024 blocks: its terrain does not follow the plain noise the preview reads)` and `Noise preview pregen 7: waiting, no preview is built in minecraft:overworld (...)` with the same reason;
  - `pregen start 0 0 256` and `pregen spawn` answered `No preview is built in minecraft:overworld (the world wraps around, ...): nothing to pregenerate there.`; the Nether's was refused for its ceiling; `pregen list` showed 7 as `waiting: ...`.
- Both fixes in one tree, 2026-12-11, once the surface rules fix (R-27) was merged and this branch rebased onto it: NeoForge 1.21.1 dev server with Antarchy 2.5.2 and its six required mods, a new world, a running task of `antarchy:thoraxis` saved beforehand. As before the rebase, `Noise preview pregen 7: waiting, no preview is built in antarchy:thoraxis (no noise generator, or a ceiling)`, the tasks of `antarchy:thoraxis` and `antarchy:cavaryn` refused, Elythia's taken. And `Noise preview of minecraft:overworld: the surface rules run column by column (ADR-134)`, with no `cannot be evaluated` and no `is guessed` line, which this branch logged in that run while it did not hold the other fix.
- A world that wraps around on the seven other pairs Exotic Worlds 1.5.5 has, 2026-12-11, this branch: NeoForge 1.21.1 (on NeoForge 21.1.268 for that run, the build Exotic Worlds asks), then NeoForge and Fabric on 26.1.2, 26.2 and 26.3 (Fabric Loader 0.20.1; on NeoForge 26.x the Ascendia Core jar Exotic Worlds nests for Fabric, which it needs). A new `torus_small` world each, a running task of the Overworld saved beforehand. Each run logged `Noise preview pregen spawn: not added, no preview is built in minecraft:overworld (the world wraps around, torus, X from -512 over 1024 blocks, ...)`, `Noise preview pregen 7: waiting, ...` with the same reason, refused `pregen start 0 0 256` and `pregen spawn` with it and the Nether's for its ceiling, listed 7 as `waiting: ...`, and logged no error of Farfield's and no mixin failure.
- Fabric production servers with the jars built from this branch's tip (Fabric Loader 0.19.5, the newest Fabric API of each version, a new world of the dev seed), 2026-12-11: 1.20.1 and 1.21.11 refused `pregen start 0 0 256 minecraft:the_nether` with the reason and took the Overworld's 27 tiles around 9000, -7000; 1.21.1 with Antarchy 2.5.2 and its seven required mods refused the Nether's and `antarchy:thoraxis`'s and took Elythia's 68 tiles. No error of Farfield's.

## Not verified

- No unit test: the reason reads the level's generator and dimension type, which `core` cannot reach, and what is left in `PreviewPregen` is one condition on it. The dev server's replies and log lines above stand in for it.
- The built jars on NeoForge, Forge and 26.x: their runs above are dev runs. Fabric's production jars ran on 1.20.1, 1.21.1 and 1.21.11; the others, and the wrapped world with the jars as shipped, are R-29's tests before the tag.
