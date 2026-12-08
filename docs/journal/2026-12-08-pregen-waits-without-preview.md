# No pregeneration where no preview is built

Found while checking the Antarchy mod beside Farfield (`2026-12-08-surface-rules-past-mixin-accessors.md`, on its own branch): two of its dimensions have a ceiling, so no preview is built there, as in the Nether.

## Found

- Dev server, 2026-12-07: `farfield pregen start 0 0 2048 antarchy:thoraxis` answered `Preview pregeneration 2: 144 tiles within 2048 blocks of 0, 0 in antarchy:thoraxis.`, while the preview logged `Noise preview of antarchy:thoraxis: not built (no noise generator, or a ceiling)`. Two minutes later `pregen list` still said `2: running, 2048 blocks around 0, 0 in antarchy:thoraxis, 0 of 144 tiles`. The Nether does the same.
- Such a task never ends. It counts as running, and a running task keeps a dedicated server of 1.21.11 and later from pausing when empty (ADR-172): read from `LodServer.keepsServerAwake` and `PreviewPregen.running`, not run.
- A dedicated server adds the spawn's task by itself (`preview_spawn_radius`). In an Overworld without preview (a superflat world: no noise generator) it added it all the same, so no operator's command is needed to get a task that waits for ever.
- Only a dimension listed in `dimension_exclude` was handled: the command refused it and its saved tasks waited (R-20).

## Done

- Extraction, no behavior changed: `PreviewDimension.refusal` gives the reason a dimension gets no preview (listed in `dimension_exclude`; no noise generator, or a ceiling; a noise that lays air), and `open` logs it, the same three lines as before.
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

## Not verified

- No unit test: the reason reads the level's generator and dimension type, which `core` cannot reach, and what is left in `PreviewPregen` is one condition on it. The dev server's replies and log lines above stand in for it.
- An empty server of 1.21.11 or later pausing again with such a task saved: not run. The task no longer counts in `PreviewPregen.running`, which is all `LodServer.keepsServerAwake` reads.
- A task of a dimension listed in `dimension_exclude`: not run again. Its reason now comes from the same `refusal` (`waiting, no preview is built in <dimension> (listed in dimension_exclude)`), where the line said `left alone, <dimension> is listed in dimension_exclude`.
- Fabric, Forge and the other Minecraft versions: not run; the three files have no version-specific code.
- The Antarchy dimensions themselves after the fix: not run again; the Nether takes the same branch (a ceiling).
