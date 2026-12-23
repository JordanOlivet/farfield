# ADR-198 — The LODs take the fog of blindness and darkness

Status: accepted, 2026-12-23. Amends ADR-033 and ADR-034 on 1.20.1 and 1.21.1.

- **Context**: ADR-033 left the fog of blindness alone, and the hand-off of 1.20.1 and 1.21.1 did the same for darkness: the game's terrain sinks into the effect's fog, and the LODs keep their own far fog and stay in view behind it (#40). On 1.21.11 and later the hand-off already gives the effect's fog to the LODs.
- **Decision**: on every version, while the player has blindness or darkness, the game's fog is kept as the game set it and the LODs take it (`TerrainFogKind.EFFECT` on 1.20.1 and 1.21.1, `TerrainFog.afterEnvironment` later). Logged once a session: `Terrain fog kept under blindness or darkness and taken by the LODs (ADR-198)`.
- **Consequence**: the game eases the effect's fog from its far plane, so the LODs past it are the fog's plain color from the effect's first frame until its end, on every version.
- **Not chosen**: easing the LODs' fog from the LOD fog distance to the effect's: a softer start, for one more rule in the hand-off and a view the game does not give beside it.
- **Limits**: the effect alone decides, not the fog's shape. A mod that takes the effect's fog away and leaves the game's normal fog has its LODs hidden past the far plane while the effect lasts; no such mod was tried. With a shader pack, the pack fogs the LODs, so what the effects hide there is the pack's.
