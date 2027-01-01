# ADR-207 — The disc waits for a preview only where one comes

Status: accepted, 2027-01-01. Amends ADR-153.

- **Context**: a player reported that the LODs of the place left disappear after a teleport (R-52). ADR-153's disc grows to the nearest hole, and a section with no preview tile over it yet counts as one. Where no preview is ever built, every such section stays "not known yet": the disc keeps the game's own view distance until its end at 60 s, and hides LODs that are meshed and ready. That is the case, with the preview setting on, on a server without Farfield, and in every dimension the preview leaves alone (a ceiling, no noise generator, a world that wraps around). After a join as after a teleport.
- **Decision**: a section the preview does not know yet holds the disc only where a preview comes:
  - in single player, unless the integrated server looked at the dimension and refused it; not decided yet counts as coming;
  - on a server with Farfield, once the mirror holds one preview tile: the protocol does not say whether the server previews a dimension, and the regions whose index has not come hold the disc meanwhile;
  - on a server without Farfield, never.
- **Unchanged**: what ADR-153 guarantees. A real section not meshed yet still holds the disc, and so does the preview where there is one.
- **Not chosen**: no disc when the place of arrival is already covered by LODs in memory, the first idea for R-52: with a preview the disc takes in the whole distance within a second of such a teleport, so there was nothing to gain. A field in the protocol's welcome: a new protocol version for a case the first tile settles.
