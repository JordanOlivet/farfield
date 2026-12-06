# ADR-190 — The server dictates the dimensions left alone

Status: accepted, 2026-12-06. Amends the stream's refusal (ADR-070).

- **Context**: `dimension_exclude` (R-20) lists dimensions where Farfield does nothing. The server's list stopped its own work (store, import, preview, pregen, streaming), but its players' clients then built their own LODs of the chunks they received there, as on a server without Farfield: the dimension was still built and drawn. The user's rule: "Le serveur dicte ce qui doit et ne doit pas être généré/rendu".
- **Decision**: the server answers a hello from a listed dimension with a refusal that names it: a welcome of session -1 whose dimension is the player's (`StreamProtocol.Welcome.excluded`). A plain refusal (streaming off, another protocol version) names none. The client remembers a named refusal for the connection (`StreamSessions`), opens no session in that dimension again, and stays in streaming mode, so client mode never starts there and nothing is drawn. The exclusion is read before the protocol version and while streaming is off, so it holds for every client that understands it. The welcome's shape is the same in every protocol version (ADR-070), so the protocol version does not change.
- **Rejected**:
  - A new message type, or a bumped protocol version: a bump would stop every 1.3.1 client from streaming on a 1.3.2 server for one setting.
  - Leaving the clients to their own `dimension_exclude`: the server owner could not enforce it.
- **Limit**: a client older than this (1.3.1 and before) reads the named refusal as a plain one and builds its own LODs there.
