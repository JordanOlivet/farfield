# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

**Farfield**, a far-distance terrain rendering mod for Minecraft using levels of detail (LOD). MC 1.20.1 (Java 17), 1.21.1 and 1.21.11 (Java 21), 26.1.2, 26.2 and 26.3 (Java 25, unobfuscated), one source tree with Stonecutter (ADR-165, ADR-171, ADR-177), NeoForge + Fabric from one codebase (MultiLoader pattern, no Architectury), and Forge 47 for 1.20.1, which has no NeoForge node (NeoForge 47.1 loads the Forge jar). Vulkan planned. Gradle runs on Java 25 (Loom 1.19, its daemon toolchain in `gradle/gradle-daemon-jvm.properties`). Public repository (ADR-066), LGPL-3.0-only (ADR-067).

It replaces our Neo-Voxy fork of Voxy. Reuse Neo-Voxy *concepts*, never copy its code as is, and never port Voxy-derived code (ADR-001).

The same holds for every other mod studied: what is written here (docs, ADRs, the journal, commits, skills) describes concepts as Farfield's own design and credits the mod by name, never its class names, constants or code.

Read first, in order: `docs/STATUS.md` (where the project stands), `docs/ROADMAP.md` (all the planned work, in order), `docs/adr/README.md` (the index of the ADRs, binding; open the ones the work touches), the plan of the subject in progress in `docs/plans/`, `docs/VISION.md`. Background and state of the art: `docs/analysis/lod-engine-state-of-the-art.md`.

## Commands

```powershell
.\gradlew.bat projectCheck               # check: static analysis, core unit tests, file size ratchet, ADR numbers, white space, roadmap (before each commit; CI runs it)
.\gradlew.bat build --no-daemon          # all projects, core unit tests, one jar per loader and Minecraft version
.\gradlew.bat :core:test                 # engine unit tests only
.\gradlew.bat :neoforge:runServer        # dev server (run dir: neoforge\run)
.\gradlew.bat :neoforge:runClient        # dev client (run dir: neoforge\run)
.\gradlew.bat :fabric:runServer          # dev server (run dir: fabric\runs\server)
.\gradlew.bat :fabric:runClient          # dev client (run dir: fabric\runs\client)
.\gradlew.bat :forge:runServer -Pmc=1.20.1   # Forge dev server (run dir: forge\runs\1.20.1\server)
.\gradlew.bat :forge:runClient -Pmc=1.20.1   # Forge dev client (run dir: forge\runs\1.20.1\run)
.\gradlew.bat runVanillaServer           # vanilla server for client mode checks (runs\vanilla-server)
```

Several Minecraft versions (ADR-165, Stonecutter): `common`, `fabric` and `neoforge` each have one node per version (`:fabric:1.21.1`, in `fabric/versions/1.21.1`), built from the branch's shared `src/` and `build.gradle`; each version's properties are in `versions/<mc>.properties`. `build` builds every version. The dev tasks above run the active version (`stonecutter.active` in `stonecutter.gradle`, the root build file); `-Pmc=<mc>` picks another. Run dirs: the paths above are 1.21.1's, another version uses `<loader>/runs/<mc>/...`. The `forge` project has 1.20.1 nodes only (ADR-177), so its tasks always take `-Pmc=1.20.1`, and `neoforge` has no 1.20.1 node. Forge 47 reads its mixin configs from the jar's manifest and needs a refmap (`forge/build.gradle`); Forge-only mixins are in `farfield.forge.mixins.json`. Version-specific code goes in Stonecutter comments (`//? if >=1.21.5 {`); a part that differs as a whole is a module of its own (a whole file: `src/versioned/<mc>/`, which also serves the later versions until one has its own folder, ADR-171). Plain renames are Stonecutter replacements in `stonecutter.gradle`; calls that changed shape go through `common/.../compat/`. Edit the sources at the active version, 1.21.1: switching it applies the replacements backwards.

Double-click launchers at the root (they open the test world `farfield-test` directly and remove a stale `session.lock` first): `client-fabric.bat`, `client-neoforge.bat`, and `clients.bat` for both at once (builds once, then one window per client). Extra arguments go to Gradle.

Releases (ADR-031): push a tag `v<version from gradle.properties>[-alpha.N]`, e.g. `git tag v0.1.0-alpha.2 && git push origin v0.1.0-alpha.2`; `.github/workflows/release.yml` publishes every loader and version's jar to Modrinth, CurseForge and a GitHub Release (one target each; a new Minecraft version adds its targets there).

Shippable jars: `neoforge/build/libs/farfield-neoforge-<mc>-<version>.jar`, `fabric/build/libs/farfield-fabric-<mc>-<version>.jar` and `forge/build/libs/farfield-forge-1.20.1-<version>.jar`, one per loader and Minecraft version. Every build also copies them to `output/` at the root (gitignored, ADR-110).

The check (ADR-186) is `projectCheck`, not Gradle's own `check`, which would compile every Minecraft version. It also checks `docs/ROADMAP.md` (`checkRoadmap`): no ID used twice, no line that looks like a subject without reading as one, no link to a missing plan or plan item. Its file size ratchet holds the source files to 600 lines: `ratchet-baseline.txt` lists the files already above, none of them may grow, and no other file may pass the threshold. It also fails when a listed file shrank and its entry was not lowered: run `.\gradlew.bat updateFileSizes`, which lowers and removes entries; never raise or add one by hand. There is no layout formatter (ADR-187, which holds the trial that ruled it out): the check holds white space hygiene only, on the same source files: no trailing white space, no tab in an indentation, a final newline. `.\gradlew.bat fixWhitespace` repairs what it reports. Static analysis (ADR-188): Error Prone runs in the Java compilations of `api`, `core` and every node of Java 21 and later (not the 1.20.1 nodes), and fails them on its own error rules and seven named ones, listed in `buildSrc/src/main/groovy/farfield-static-analysis.gradle`; dead code (`UnusedVariable`, ADR-203) fails `api`, `core` and the 1.21.1 nodes only, since code that only some versions read looks dead in the others; `projectCheck` compiles `:common:1.21.1` for it, and `checkPython` runs `ruff check` on the Python tools with its default rules (`ruff.toml`). `checkPythonTests` runs the unit tests of the tools of `dev/rehearsal` (`dev/rehearsal/tests`), on Python 3.12 or later that uv provides. A finding is fixed; a rule is never turned off for one line without its reason on that line. The check runs `uvx`, so [uv](https://docs.astral.sh/uv/) must be on the `PATH`.

CI: `.github/workflows/build.yml` calls `JordanOlivet/ci-workflows`: the build, then the check.

## Machine setup (ADR-042)

- Copy `local.properties.example` to `local.properties` (gitignored) and set this machine's paths. Anything machine-specific goes there, as a key; never write a path outside the repository into a tracked file, cite the key instead (`<farfield.corpus.dir>/<world>`).
- Run dirs are gitignored and set up from `dev/`: `runClient`, `runServer` and `runVanillaServer` first copy the files missing from the run dir (`eula.txt`, `server.properties`, `ops.json`, `options.txt`, the test world), and never overwrite one. The test world, its seed and the places worth a look: `docs/test-worlds.md`. To reset a run dir file or the test world, delete it; the next run copies it again.
- Project skills are in `.claude/skills/` (tracked); autoharness counters (`.ledger.jsonl`, `.sidecar.json`) and its evidence files (`references/evidence-*.md`, raw session excerpts) stay local (ADR-182).

## Test levels

| Level | Command | Runs in CI |
|-------|---------|------------|
| unit | `.\gradlew.bat :core:test` (JUnit 5, the engine in `core`), `.\gradlew.bat checkPythonTests` (the tools of `dev/rehearsal`) | yes |
| integration | absent: no test boots the game yet. In its place, a dev server scripted through stdin and read from its log (below) | no: by hand |
| end-to-end | absent: nothing drives a client in a test. In its place, a dev client's log and capture, then the user's test in his real install | no: needs a window and a GPU |

- Minecraft side: dev servers/clients boot with no error, then the user tests in his real install. His game log is `latest.log` in the `farfield.gameLogs.dir` folder of `local.properties`, not in the run dirs.
- Prove a code path ran from logs: a path that logs nothing on success cannot be verified, add one `info` line on the success branch.
- Dev servers read console commands from stdin, so a check can be scripted: `(sleep 90; echo "farfield import"; sleep 20; echo stop) | ./gradlew.bat :neoforge:runServer --no-daemon --console plain > log` (Git Bash). Stopping with `stop` closes the LOD stores and logs their counters.
- Client mode (E.6) is checked against the vanilla server of `runVanillaServer` (1.21.1, or `-Pmc=<mc>` in `runs/vanilla-server-<mc>`; downloaded from Mojang's piston-meta manifest, JDK 21, `online-mode=false`, `Dev` operator, the test world; reads stdin like the dev servers): `runClient -PquickPlayServer=localhost:25565 -PclientUsername=Dev` joins it with a stable offline name. Use spectator mode before `/tp` high up, or the player falls.
- Scripted dev clients (window capture, chat commands, clicks) work only while the Windows session is unlocked and the user is not using the PC; ask first. `-PquickPlay=<save>` opens a world directly (`runClient`, both loaders); build its LODs beforehand with the dev server pointed at the save (`level-name=saves/<save>` in `server.properties`, restore it after). Capture the window with `PrintWindow` (flag 2) from a DPI-aware process: it works while other windows cover the game.
- Farfield beside another mod, or one scene on several loaders and versions: `uv run dev/rehearsal/mod-check.py run <scene.cmd> <loader>:<mc>... --kit <dir>` (its `--help` has the rest). It waits for other games to close, sets the run dir aside, plays a copy of a world, puts everything back, then reports from the logs and writes a sheet of the captures. After a killed run: `mod-check.py restore`.
- A dev client in a minimized window (`-PagentWindow=minimized`, `mod-check.py`) is launched without asking the user, since 2027-01-01; one that opens in front or takes the keys is asked first.
- Several sessions may run at once, here or in another project. Before each launch of a client or a server, each one of a series too, list the game JVMs: while another session's game runs, wait, and give up after 30 min. Close only the JVM whose command line holds this run's dir.

## Hot paths

- The engine in `core`: chunk decoding and import, meshing, the noise preview's tiles, storage, a world's build. Measured with the JMH benchmarks of `core/src/jmh`: `.\gradlew.bat :core:jmh -PjmhIncludes=<regex>` (for example `MeshBenchmark`), `-PjmhProfilers=gc,stack` for profilers. Compare the same benchmark before and after the change.
- The LOD renderer's frame on the client (selection, uploads, draws). Measured in a running client from its `LOD renderer:` log line (`-Dfarfield.perfLogs=true`), as an A/B of the two jars, back to back; the `farfield-render-perf-probe` skill holds the protocol.
- A client timing is taken at the worst case the user can set: a window of 3840x2019 (`overrideWidth` and `overrideHeight` in the run dir's `options.txt`, for a minimized window too, which otherwise falls back to 854x480; the `LOD detail:` log line must say `window height 2019`), `fov:0.0`, the maximum draw distance (`/farfield fog 33554432`, or the client's `fog_distance` key), a render distance of 32, and the heaviest variant of the scenario (a new world, a flight at speed, through a server). Read the settings back in the log, restore the options after, and say in the report that the run was at the worst case.
- Two jars are compared back to back in one session only. The PC is shared: another program on the GPU has doubled a run's times more than once. When a run is off a known baseline at the same spot, ask the user whether the PC was in use before suspecting the code.
- A compatibility fix for another mod costs nothing on the frame without its case (ADR-194). With the mod absent, or its effect not in play, it adds at most a comparison of values the frame already holds: no call into the game or the other mod, no lookup, no allocation. With its case, it decides once and keeps the answer until the values it reads change. Its pull request gives the `LOD renderer:` line before and after at the worst case, without the mod and with it.

## Architecture

The project layout is ADR-006.

| Project | Content | May import Minecraft |
|---|---|---|
| `api` | Public API surface: the client API, LOD depth for other mods (ADR-173, `docs/api/`); `api.internal` is not API | No |
| `core` | The engine: data model, storage, meshing, LOD selection, jobs, protocol | No |
| `common` | Minecraft-facing code compiled against vanilla (NeoForm + Parchment) | Vanilla only |
| `neoforge`, `fabric`, `forge` | Entry points, platform services, loader events | Yes |

- `api` and `core` never import `net.minecraft`, `com.mojang`, `net.neoforged`, `net.minecraftforge` or `net.fabricmc`. Everything testable lives there. Both compile at Java 17's level, since the 1.20.1 jars run on Java 17.
- `common` never imports loader APIs. Loader-specific behavior goes through `ServiceLoader` services in `common/.../platform/services/`, implemented in each loader and declared in `META-INF/services/<fully qualified interface>`.
- Loader jars are compiled from the sources of `api` + `core` + `common` + the loader project (`buildSrc/.../multiloader-loader.gradle`).
- Rendering (ADR-007): GPU-driven, OpenGL 4.6 first behind an RHI; Vulkan for 26.x later. Data model (ADR-008): 3D paletted bricks with a mip pyramid.

## Departures from the global rules

The process (plan, branches and pull requests, review, definition of done, ADRs, journal, status) is the one of the user's global rules (ADR-185). What is specific here:

- Everything in git and on GitHub is in English: code, comments, docs, this file, commits, PRs. Talk to the user in French.
- The journal is `docs/journal/`, one file per subject. The daily logs of `docs/progress/` end on 2026-12-02 and stay as an archive: read them for what came before, never add to them.
- The roadmap, `docs/ROADMAP.md`, holds all the planned work (the global rules); `docs/IDEAS.md` is gone, an idea goes to its "Not scheduled". Plans in `docs/plans/` as checklists with item IDs; tick `[x]` only for what was verified, `[~]` names what remains, `[-]` gives the reason. Several roadmap subjects link to an item of `milestone-2.md`, which is ticked there.
- Commits carry `Co-Authored-By: Claude <model> <noreply@anthropic.com>` when Claude wrote the change.
- The integration and end-to-end test levels are absent (see "Test levels").
- The Markdown files are not hard-wrapped: one line per paragraph and per list item (ADR-185). Only the archived daily logs of `docs/progress/` keep the wrap they were written with.

## Gotchas

Windows:

- A backgrounded or killed Gradle run orphans the game JVM. Sweep leftovers: `Get-CimInstance Win32_Process -Filter "Name = 'java.exe'" | Where-Object { $_.CommandLine -match 'farfield' }` (exclude Gradle daemons, and the game of another session's run dir).
- Run-dir config files (`eula.txt`, `server.properties`) must be ASCII without BOM: a PowerShell `>` redirect writes a UTF-8 BOM and the server ignores the first key.
- Never round-trip source files through Windows PowerShell 5.1 text cmdlets (`Get-Content -Raw` without `-Encoding` mangles UTF-8, `Set-Content -Encoding utf8` writes a BOM javac rejects). Use the edit tools or Python.
- Git Bash rewrites `branch:path` arguments (`git show main:docs/x.md` fails with "ambiguous argument"): prefix with `MSYS_NO_PATHCONV=1`.
- A dev client started while the session is locked never renders past the loading screen.
