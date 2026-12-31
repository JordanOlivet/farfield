# Traps met splitting LodRenderer (2026-12-31)

- The level lock is read from the selectors (`SelectionThread.locked`), not from the setting. They differ until the next selection.
- The outer class's fields are in the order the classes need each other. The compiler catches a field read before its line in an initializer, not one read inside a constructor.
- A counter emptied with each stat line must be emptied with the performance logs off too, or the first line after turning them on counts since the start.
- Stonecutter's replacements of 26.x write the simple name `GlCompat`: a file with a replaced call must import it, or 26.3 alone fails to compile.
- Comments and shaders cite the old class (`LodRenderer.CULL_INTS`, `LodRenderer.updateHandOver`). Two review agents found these; grep for the old name after each move.
- A javadoc left above the wrong member after a move reads as a fact about the new member. Check each javadoc against the member below it.
- Sinks that nothing reads (`drawSink`, `wantSink`) were dropped with the move; check for readers before deleting one.
