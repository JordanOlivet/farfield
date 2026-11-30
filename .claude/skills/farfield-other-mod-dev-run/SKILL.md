---
name: farfield-other-mod-dev-run
description: Use when a dev run must load another mod's jar.
category: minecraft-modding
---

# Load another mod's jar beside Farfield in a dev run

Keep the other mod's jar in the scratchpad and add it to the run through a test-only Gradle init script passed with `-I`. Never commit the script, and never copy the jar into the repository.

- The script adds a `flatDir` repository to the loader project and a `modRuntimeOnly` dependency on the jar's `group:name:version`. Written for `:forge:1.20.1` on 2026-11-30 (`p.path == ':forge:1.20.1'`); Forge 1.20.1 is the only Forge node.
- Pick the jar whose file name holds the loader and the Minecraft version under test. A jar of another loader does not load.
- Verified on 2026-11-30 with Living Horizons 1.14.2 on Forge 1.20.1: the flat folder holds the jar as `<name>-<version>.jar`, the run takes `-I <script>` before the task, and the log said `Living Horizons is ready` with no mixin failure. Before reading any result, grep the game log for the other mod's id; no id line means the jar did not load, and the run proves nothing.
- NeoForge and Fabric dev runs load a production jar dropped in the run dir's `mods` folder as it is; only Forge 1.20.1 (SRG names) needs the remapping.
- A jar that will not enter a world on the target version is not a Farfield failure until it fails alone: run it without Farfield first. If it still fails, take that mod's build listed for the version (Living Horizons on 26.3: see `farfield-mod-compat-bridges`).
- Read the other mod's loader requirement before a Fabric launch (`depends` in its `fabric.mod.json`): a jar that asks for a newer Fabric Loader stops on the loader's own dialog, which shows on the user's screen even in a minimized run. Pass `-Pfabric_loader_version=<version>` for that run.
- Before the final build, delete the script's effect and check `git status` shows neither the script nor the jar.
