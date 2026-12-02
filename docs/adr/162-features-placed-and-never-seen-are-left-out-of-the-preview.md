# ADR-162 — Features placed and never seen are left out of the preview

Status: accepted, 2026-11-16. The user: "pourquoi traiter des choses qui
n'arriveront jamais dans la vue ? On le fait aussi".

- **Context**: the cost guard (ADR-131) left out a feature only when it
  cost at least half a millisecond a chunk for few kept blocks. A cheaper
  feature that keeps nothing still ran in every chunk: geodes (73 to 173 ms
  a tile on the pack server), glow lichen.
- **Decision**: a feature that set blocks in `MIN_PLACEMENTS` (32) chunks
  of a biome, with none of them kept by the preview, is left out in that
  biome whatever its cost; the re-checks (one chunk in 64) bring it back at
  its first kept block, which counts for good. Placements, not runs: a rare
  feature (a desert well) sets nothing in most chunks. The costs file keeps
  each feature's placements (version 2; an older file is measured again).
- **Left**: a feature that reaches the surface rarely, after 32 placements
  unseen, shows 64 times less often until a re-check catches one.
- **Checked**: built; a dev server run. Not checked: the pack server.
