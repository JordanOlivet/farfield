# ADR-203 — Dead code fails the check

Status: accepted, 2026-12-31. Amends ADR-188.

- **Context**: ADR-188 left Error Prone's `UnusedVariable` off, dead code being a batch of its own. That batch is done (R-14, `docs/journal/2026-12-31-dead-code.md`), and the user wants it not to come back.
- **Decision**:
  - `UnusedVariable` is an error in `api`, `core` and the nodes of 1.21.1, the version the sources are written at. `projectCheck` compiles `api`, `core` with its tests and its benchmarks, and `:common:1.21.1`, CI's build the loaders' nodes too.
  - The parameters of a mixin's injected method are left out, by the annotation of its injector: they repeat the game method's own. The list of injectors is in `farfield-static-analysis.gradle`; an injector used for the first time is added there.
  - What 1.21.1 does not read but another version does takes `@SuppressWarnings("UnusedVariable")`, with the version that reads it in a comment on that line. Two such places today.
- **Not chosen**: the rule in every node. Code that a Stonecutter branch leaves out looks dead in the versions without it: 21 places on 1.21.11 and later, each one to silence for nothing.
- **Limits**: dead code in a branch or a versioned file of another version is not seen. The init script in R-14's journal lists it by hand. `UnusedMethod` stays off: it reports mixin methods, which the game calls by injection.
