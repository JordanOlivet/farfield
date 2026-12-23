# The retests' scripts as one tool (R-38)

## Plan (the user's choices, 2026-12-23)

- Goal: the scripts of the 1.4.0 retests (R-29, R-36), kept in two folders outside the repository, become one tested tool in `dev/rehearsal/`; the two folders are deleted once it is merged.
- Scope: dev clients on NeoForge, Fabric and Forge, the Forge 1.20.1 production client, a dev server with a client that joins it. Left out: the Forge production server (used once) and a command that compares two builds (the tool is run in the worktree of each).
- Test level: unit tests for all that needs no game (the run dir put back, the kit, the report), in `projectCheck`; then one real run of each mode, granted by the user as one series.
- Risk: the tool moves the developer's own files away and back. It renames them and writes a manifest first, so a killed run loses nothing.

## What was done

- `dev/rehearsal/mod-check.py` and its modules in `dev/rehearsal/modcheck/`: `run`, `report`, `restore`. The four copies of the same runner had drifted apart; it keeps the checks each one had learned (a game already running, an earlier backup, Gradle gone before the scene's end, two failures in a row).
- A dev client starts from `dev/client/options.txt` and an empty config instead of the run dir's own, so two machines run the same thing.
- `fetch-mods.py` takes `latest`, prints what each jar needs, and `--strip-logo` makes the test copies NeoForge 26.2 and later need.
- Three scenes from the retests: `mod-fog.cmd`, `effect-fog.cmd`, `shader-pack.cmd`.
- The report, tried on the logs of the Antarchy retest (five pairs): Forge 47 names most mods in `debug.log` only, so that file is collected too; errors that differ by their coordinates are counted as one (21,269 lines of one worldgen error on 26.3).

## Left out of the tool

- Downloads from CurseForge (Nether Overworld, Living Horizons): their addresses are in the skill `farfield-other-mod-dev-run`; the jars go into the kit by hand.
- The scripts that waited for a tag's CI and release: used once, a matter for the release skill.
- The worst-case performance series: the skill `farfield-render-perf-probe`; the tool's `--option` and `--setting` can set its values.

## Found on the way

- A bug planted to see a test fail made it loop for ever; the time limit killed `uv` and not its Python child, which took 25 GB and crashed two runs of another session. The test's wait is now bounded. The same trap held in the tool itself: killing Git's `bash.exe` or `gradlew.bat` leaves what they started, so it ends whole process trees.
- The review by an agent without the author's context found 15 points, 8 of them important, and four more in the fixes, all fixed: among them a game that could still start on the files put back, one backup folder per pair although two pairs share `versions/<mc>.properties`, a jar of the wrong loader reported clean, and a clean report for a run that drew no LOD.
- The real runs found four more. A Forge production client has no `debug.log` and names its jars, not their ids. `drawn` keeps its last count while the LODs are off. A mod can leave a folder of its own in the run dir (`mru/`): the tool now names what is new there and leaves it, since the game's own first-launch files look the same. `dev/rehearsal/run-commands.sh` ends with `exec`, which on Windows puts Rehearsal's script out of reach of a process tree's end: the runner of a failed launch lived on for its whole 600 s, so the tool starts Rehearsal's script itself, and a test ends a real process.

## Verified (2026-12-24, in the branch's worktree, windows minimized, Fog by IMB11 as the other mod)

- Its run dirs were first filled with a copy of the main checkout's, and every file but the logs was hashed before and after each run: config, mods, options, saves and `versions/` came back identical each time. What differed: the loader's cache of remapped mods, `usercache.json`, `farfield/looks.bin` and the files of a first launch.

| Run | Result | Time |
|---|---|---|
| Fabric 1.21.1, NeoForge 26.3 (pinned to 26.3.0.118) | clean, 417 and 424 sections drawn, 72 % and 76 % of the pixels differ without the LODs | 67 s, 83 s |
| Fabric 1.21.1 server on a new world and its client | clean, 436 sections, streamed from the server, the world kept in the results | 92 s |
| Forge 1.20.1 dev client, the mods remapped | clean, 420 sections | 49 s |
| Forge 1.20.1 production client | clean, 417 sections | 66 s |
| Fog without the mods it needs | refused by the loader, seen and closed after 13 s, exit 1, no process left | 13 s |
| The tool killed while Gradle was building | `restore` refused while Gradle ran, then put everything back | |
| `effect-fog.cmd`, `mod-fog.cmd` on Fabric 1.21.1 | clean; the captures under each effect are the same with and without the LODs (0.00 %) | 68 s, 111 s |

- The failure and the two scenes ran on the final code. The server run and the two Forge runs came before the last change (how the scene's script is started, how a jar is recognized, how a server or a production client that hangs is ended); the production run's report was read again after it.
- Each of the 50 unit tests was seen failing once, on a bug planted for it.

## Not verified

- `shader-pack.cmd` through the tool, and `--production` past its time limit.
- A kill while the game itself runs: only the Gradle build was cut.
- Also run before the last changes only: the server and the two Forge modes (see "Verified").

## Closed (2026-12-24)

- Merged by rebase as `eace61a1` (PR #42, CI green with the 50 Python tests, one of them skipped there: it ends a real Windows process). `7f8e4f27` completes the skill with where Forge names its mods.
- The two folders of the retests' scripts and their handoff notes are deleted, on the user's word. Kept on this machine, outside the repository: the script that tags a release once its CI is green and follows its publication.
