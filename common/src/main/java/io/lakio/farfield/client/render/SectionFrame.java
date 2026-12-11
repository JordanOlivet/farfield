package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.compat.ExoticWorlds;
import io.lakio.farfield.core.LodKey;
import io.lakio.farfield.core.world.WorldWrap;
import net.minecraft.world.level.Level;

import java.util.function.LongConsumer;

/**
 * The two frames of a world that wraps around (roadmap R-23). The renderer
 * works in the game's frame, where the player walks past the world's edge
 * into a copy of the world; the store, the mirror and the stream hold each
 * section once, at its position inside the world. This turns a key of the
 * renderer into the store's ({@link #fold}) and a written section of the
 * store into the renderer's keys around the camera ({@link #copies}). In an
 * endless world both frames are the same and every method answers as is.
 * Immutable.
 */
final class SectionFrame {

    /** An endless world: one frame. */
    static final SectionFrame PLAIN = new SectionFrame(null);

    /**
     * What {@link #fold} answers for a section that is not one whole section
     * of the world: a level-0 key past the world border, which no store and
     * no server index holds.
     */
    static final long NONE = LodKey.pack(0, LodKey.XZ_MAX, LodKey.Y_MAX, LodKey.XZ_MAX);

    private final WorldWrap wrap;

    private SectionFrame(WorldWrap wrap) {
        this.wrap = wrap;
    }

    /** The frame of a level: {@link #PLAIN} unless a mod wraps it around. */
    static SectionFrame of(Level level) {
        WorldWrap wrap = ExoticWorlds.wrapOf(level);
        if (wrap == null) {
            return PLAIN;
        }
        Farfield.LOG.info("LOD renderer: {} wraps around ({}): its LODs are drawn past its edge, up to {} blocks away",
                level.dimension().location(), wrap, wrap.viewBlocks());
        return new SectionFrame(wrap);
    }

    /** The store's key of the renderer's section {@code key}, or {@link #NONE}. */
    long fold(long key) {
        if (wrap == null) {
            return key;
        }
        long folded = wrap.foldSection(LodKey.level(key), LodKey.x(key), LodKey.z(key));
        return folded == WorldWrap.NOT_WHOLE ? NONE
                : LodKey.pack(LodKey.level(key), WorldWrap.x(folded), LodKey.y(key), WorldWrap.z(folded));
    }

    /** Whether the renderer's section lies across an edge of the world: drawn as its children. */
    boolean crossing(long key) {
        return wrap != null && wrap.crossesEdge(LodKey.level(key), LodKey.x(key), LodKey.z(key));
    }

    /** The renderer's keys of the store's section {@code key} around the camera at {@code (camX, camZ)}. */
    void copies(long key, double camX, double camZ, LongConsumer out) {
        if (wrap == null) {
            out.accept(key);
            return;
        }
        wrap.sectionCopies(LodKey.level(key), LodKey.x(key), LodKey.z(key), (int) Math.floor(camX),
                (int) Math.floor(camZ),
                copy -> out.accept(LodKey.pack(LodKey.level(key), WorldWrap.x(copy), LodKey.y(key), WorldWrap.z(copy))));
    }

    /** Whether the world wraps around, so has no preview (ADR-191). */
    boolean wraps() {
        return wrap != null;
    }

    /** How far the world lets a view reach, in blocks: half its loop, so each place is drawn once. */
    double reach() {
        return wrap == null ? Double.POSITIVE_INFINITY : wrap.viewBlocks();
    }

    /** The draw distance in blocks: at most {@link #reach()}. */
    double reach(double distance) {
        return Math.min(distance, reach());
    }
}
