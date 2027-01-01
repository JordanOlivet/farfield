# ADR-207 — The disc waits for a preview only where one comes

Status: accepted, 2027-01-01. Amends ADR-153.

- **Context**: a player reported that the LODs of the place left disappear after a teleport (R-52). ADR-153's disc grows to the nearest hole, and a section with no preview tile over it yet counts as one. Where no preview is ever built, every such section stays "not known yet": the disc keeps the game's own view distance until its end at 60 s, and hides LODs that are meshed and ready. That is the case, with the preview setting on, on a server without Farfield, and in every dimension the preview leaves alone (a ceiling, no noise generator). After a join as after a teleport.
- **Decision**: a section the preview does not know yet holds the disc only where a preview comes:
  - in single player, unless the integrated server looked at the dimension and refused it; not decided yet counts as coming;
  - on a server with Farfield, for the first 15 s of the session in a dimension, then only if the server sent or confirmed a tile in it (`PreviewSign`): the protocol does not say whether the server previews a dimension, and its first tiles take seconds;
  - on a server without Farfield, never.
- **Unchanged**: what ADR-153 guarantees. A real section not meshed yet still holds the disc, and so does the preview where there is one.
- **Not chosen**: no disc when the place of arrival is already covered by LODs in memory, the first idea for R-52: with a preview the disc takes in the whole distance within a second of such a teleport, so there was nothing to gain. A field in the protocol's welcome: a new protocol version for a case the first tile settles. The tiles the mirror holds as the sign: at a first visit it holds none, and the disc would show far real terrain past a gap before the first tile.
- **Limit**: a dimension a server with Farfield does not preview keeps its LODs behind the disc for up to 15 s at the first entry. One whose preview was turned off after it sent tiles can still hold the disc for 60 s, when it is a LAN host or the dimension is refused since: it confirms the old tiles.
