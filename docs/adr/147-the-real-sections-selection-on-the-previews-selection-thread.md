# ADR-147 — The real sections' selection on the preview's selection thread

Status: accepted, 2026-11-13. Item 3 of the same list.

- **Context**: after ADR-146 the selection of the real LOD sections was
  the render thread's largest step left in flight; ADR-143 had already
  moved the preview's selection to the thread `farfield-preview-selection`.
  Each selection also marked every section it relied on to descend (tens of
  thousands) as used.
- **Decision**:
  - The selection job runs the real selector, then the preview's, on that
    thread; the render thread applies the result. It reads snapshots kept
    up to date incrementally by the render thread: the resident real
    sections, their octant masks, the resident preview sections.
  - A worker-owned existence cache; the render thread queues its changes
    (`existenceOps`) instead of touching it.
  - `StreamClient`'s server index (`remote`, `knownRegions`) is written
    under a read-write lock and read under its read side by the selection;
    the regions the selection wants an index of are queued and asked for on
    the client thread at each frame.
  - The detail and the forced level are taken at the job's start.
  - The relied-on sections are no longer marked: the evictions ask the last
    selection's relied sets before evicting a section.
- **Checked**: Fabric pack, same flight: render thread 1.5 to 1.65 ms a
  frame in flight (selection 0.37 to 0.52 ms, commands 0.34 to 0.40 ms),
  GPU about 3.5 ms; holes only while loading and right after a teleport.
  Multiplayer (Fabric dev server, NeoForge dev client): streaming works,
  render thread 1.5 to 1.8 ms in flight, no exception. Not checked: the
  user's own sprinting flight, the NeoForge pack.
