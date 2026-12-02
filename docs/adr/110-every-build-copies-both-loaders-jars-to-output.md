# ADR-110 — Every build copies both loaders' jars to output/

Status: accepted, 2026-10-30.

- **Context**: the user: "c'est assez embêtant d'aller à chaque fois
  chercher chaque jar dans les sous dossiers".
- **Decision**: the shippable jar task of each loader (`remapJar` on
  Fabric, `jar` on NeoForge) is finalized by `copyJarToOutput`, which
  copies the jar into `output/` at the repository root (gitignored) and
  deletes that loader's previous jar there. Sources jars stay in
  `build/libs`.
- **Result**: from an empty `output/`, `:neoforge:jar :fabric:remapJar`
  logs both copies; after `gradlew build` the two files there have the
  same sha256 as the jars in `build/libs`.
