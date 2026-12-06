# 2026-12-06: the 1.20.1 Fabric jar without the Sodium config entrypoint (R-11)

Branch `fix/fabric-1201-entrypoint`. Roadmap R-11, version 1.3.2; plan `plans/port-1.20.1.md`, A.6.

## Found

- `fabric/src/main/resources/fabric.mod.json` is shared by every Minecraft version and names the `sodium:config_api_user` entrypoint (`FarfieldSodiumConfig`, Sodium's video settings pages). Sodium's config API starts with Sodium 0.8, so from 1.21.1: on 1.20.1 the class is left out (`common/src/versioned/1.20.1/excluded.txt`) while the jar's metadata still named it. Only Sodium 0.8 and later read that entrypoint, so nothing loaded it and nothing broke: the fix is for tidiness.
- A JSON file takes no Stonecutter comment, and a copy of the whole file in `src/versioned/1.20.1/resources` would drift from the shared one.

## Done

- `fabric/build.gradle`: on a version without `sodium_api_version` (the same signal that adds Sodium's API to the compile classpath), `processResources` takes the entrypoint out of the processed `fabric.mod.json`, and fails the build if the entry is no longer there to take out, so a rename in the shared file cannot go unnoticed.

## Verified

- `.\gradlew.bat :fabric:1.20.1:build :fabric:1.21.1:build`: BUILD SUCCESSFUL. The 1.20.1 jar's `fabric.mod.json` has the entrypoints `client`, `main`, `modmenu` and no `FarfieldSodiumConfig` class; the 1.21.1 jar keeps `sodium:config_api_user` and its class. The two files hold otherwise the same JSON (only `depends` differs: Minecraft and Java versions), key order kept; the rewritten 1.20.1 file is indented by 4 spaces instead of 2, with LF line endings.
- Fabric 1.20.1 dev server (`:fabric:runServer -Pmc=1.20.1`, a fresh `world-1.20.1`), which reads the processed file: Fabric Loader loaded `farfield 1.3.1` among 47 mods, `Done (13.229s)`, no ERROR line.
- The guard, seen failing once: with the key it removes renamed in the build script, `:fabric:1.20.1:processResources` failed with `fabric.mod.json names no sodium:config_api_user entrypoint to take out`; the name put back, it passed.
- No test level reaches a build script: the jars' metadata, read above, and the dev server stand in for one.
- Review (an agent without this session's context): no bug. Fixed: `minecraft_version` read inside the task action, which a configuration cache would refuse; a comment that sat under the wrong line and one that told the story of the fix; this journal's wording on what else differs.

## Not verified

- A 1.20.1 Fabric client: the change touches metadata only, which the server's loader already parsed.
