---
name: farfield-dev-server-matrix
description: Use when a fix needs proof on every loader or version.
category: minecraft-modding
---

# Prove a fix on every loader and version: a series of dev servers

Run the dev servers one at a time, never in parallel, and gate each launch on no other game running. Read each run's summary before starting the next. A fix claimed for all versions is proven only when every pair of its matrix has its own summary line.

1. Build the pair list from what the fix claims. Forge exists on 1.20.1 only (`:forge:runServer -Pmc=1.20.1`, run dir `forge/runs/1.20.1/server`). NeoForge and Fabric exist on 1.20.1 where a node exists, plus 1.21.1, 1.21.11, 26.1.2, 26.2 and 26.3. Run dirs: `neoforge/run` and `fabric/runs/server` for 1.21.1, `neoforge/runs/VERSION/run` and `fabric/runs/VERSION/server` for the others. The Gradle task names the node, as `:fabric:1.21.1` does: `:neoforge:compileJava` fails with `Task not found`, while `:neoforge:1.21.1:compileJava` is the task of that node.
2. Gate each launch with `scripts/wait-games.ps1`: exit 0 when no game JVM of any session is alive, exit 3 after 30 minutes. A 3 aborts the series.
   The same gate holds before a Gradle build on a PC that another session may be benching: a compile loads the CPU and skews that bench's numbers. Check the game JVMs first; when a build already ran under a bench, say so to that session, with its window (2026-12-31: a build from 15:26 to 15:27:30 ran while a game of another session, named `Bench`, was up).
3. Before each launch, seed the state the fix reads into the world folder, and keep each changed `server.properties` as `.orig`. After the run, restore it and delete what the run added: list the run dir with `ls -A` before, and `comm -13` against that list after.
4. Feed console commands from a `.sh` file of `echo` and `sleep` lines, not from a text file: a text file sends its `sleep` lines to the server as commands. Start the feed after the server's first `Done`.
5. Read each run through its summary: the `Done (` line, `farfield error lines: 0`, `BUILD SUCCESSFUL`, and the state lines. The console prefixes them with `(Minecraft)`, so grep the id and the state (` ID: waiting`), not `]: `.
6. Driver: copy `templates/series-run.sh`, set its pairs, `bash -n` it, run it in the background, and read its summary file. Do not read the task output while it runs.
7. Report a table with one row per pair and its summary line. A pair that did not run is "not run", with its reason. Before a merge or a "tout est testé" claim, write the full matrix (loader x version x variant, with and without the mod) and mark each cell run or not run; never say "everything that could run ran" without that table. The user checks completeness himself, and a missing cell found after the claim costs a retraction.
7a. Production jars are a separate row set from dev runs. On Fabric, run the built jars on production servers (intermediary names, no dev mappings) for at least the versions the jar ships to; dev runs do not prove the runtime names of the production jar. Put the production runs in the journal's verified list and the dev-only pairs in "Not verified" with the reason.
8. A fix that answers another mod's case is proven as an A/B on each pair: run the pair without the fix, then with it, on the same world, and put both summary lines in the row. Both lines matching with no warning and no mixin failure is the proof that the fix costs nothing where its case is absent. Restate "not verified" for the combinations never run (for example both fixes together on the current commits) until a run covers them.

A series of clients rather than servers, or a server with a client that joins it: `dev/rehearsal/mod-check.py` (its `--help`), which gates each launch, restores the run dirs and reports by itself.

Mod jars loaded beside Farfield: see `farfield-other-mod-dev-run`.
