package io.lakio.farfield.client.render;

import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * When the selection runs again: something asked for it, the camera moved 8
 * blocks or turned, or a second passed; never more often than its cost
 * allows. Render thread.
 */
final class SelectionTrigger {

    /** The selection runs again when the camera moved this far (squared blocks)... */
    static final double RESELECT_DISTANCE_SQ = 8 * 8;
    /** ...or when the view turned by more than about 25 degrees: the wanted meshes go in view order. */
    private static final double RESELECT_TURN_COS = 0.9;
    /** ...or after this long anyway... */
    private static final long RESELECT_NANOS = 1_000_000_000L;
    /** ...but never sooner than this after the last one (ADR-140)... */
    private static final long MIN_RESELECT_NANOS = 40_000_000L;
    /**
     * ...nor than this many times the last one's own time (ADR-143): a
     * selection keeps at most about a fifth of the render thread, however far
     * it reaches.
     */
    private static final long SELECTION_SHARE = 5;

    private boolean selectionDirty = true;
    private long selectionTime;
    /** The last selection's time on the render thread. */
    private long lastSelectNanos;
    private double selectedX;
    private double selectedY;
    private double selectedZ;
    private float selectedLookX;
    private float selectedLookY;
    private float selectedLookZ;

    /** Something the selection reads changed: it runs again as soon as its cost allows. */
    void ask() {
        selectionDirty = true;
    }

    /** Whether a selection is due in the frame started at {@code now}. */
    boolean due(Vec3 cam, Vector3f look, long now) {
        double dx = cam.x - selectedX;
        double dy = cam.y - selectedY;
        double dz = cam.z - selectedZ;
        boolean turned = look.x * selectedLookX + look.y * selectedLookY + look.z * selectedLookZ < RESELECT_TURN_COS;
        // At most one selection per MIN_RESELECT_NANOS (ADR-140): in flight each new mesh made the
        // next frame select again, a selection every frame.
        return (selectionDirty || turned || dx * dx + dy * dy + dz * dz > RESELECT_DISTANCE_SQ
                || now - selectionTime > RESELECT_NANOS)
                && (selectionTime == 0 || now - selectionTime
                        >= Math.max(MIN_RESELECT_NANOS, SELECTION_SHARE * lastSelectNanos));
    }

    /** A selection starts from here. */
    void started(Vec3 cam, Vector3f look, long now) {
        selectionTime = now;
        selectedX = cam.x;
        selectedY = cam.y;
        selectedZ = cam.z;
        selectedLookX = look.x;
        selectedLookY = look.y;
        selectedLookZ = look.z;
        selectionDirty = false;
    }

    /** The last selection, applied whole, took this long on the render thread. */
    void took(long nanos) {
        lastSelectNanos = nanos;
    }

    /** The chunk the last selection's camera was in. */
    int chunkX() {
        return (int) Math.floor(selectedX) >> 4;
    }

    int chunkZ() {
        return (int) Math.floor(selectedZ) >> 4;
    }
}
