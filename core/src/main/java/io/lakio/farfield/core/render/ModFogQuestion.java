package io.lakio.farfield.core.render;

import java.util.function.LongSupplier;

/**
 * Whether another mod's terrain fog follows the render distance (ADR-196), told by asking the game's
 * fog setup once more with the LOD fog distance in the place of the far plane: a fog that follows the
 * render distance comes back further, a constant one comes back the same. No threshold and no list of
 * mods: the mod's own code answers.
 *
 * <p>Paid only where a mod changed the fog: the game's own fog is told by its formula and never asked,
 * and an answer is kept with the values that led to it, so a fog that does not change is asked once.
 *
 * <p>A question goes {@link #ask}, {@link #answer} (the setup at the distance asked), then
 * {@link #settle} (the setup at the far plane again).
 */
public final class ModFogQuestion {

    /**
     * Questions in a row that a fog changing from one question to the next answered as constant, after
     * which the questions rest: a fog that moves a little every frame and comes back the same at any
     * distance (Living Horizons' haze) would cost two more setups a frame for good, for the rule of its
     * distances it keeps anyway. A fog that follows answers so at its first question.
     */
    public static final int CONSTANT_ANSWERS_LIMIT = 60;

    /**
     * While the questions rest, one a second at most: each constant answer rests them again, an answer
     * that follows ends the rest. Not for the session: another mod's fog met later (a dimension whose fog
     * follows the render distance) is still told within a second.
     */
    public static final long REST_NANOS = 1_000_000_000L;

    private float foundStart = Float.NaN;
    private float foundEnd = Float.NaN;
    private float farPlane = Float.NaN;
    private float asked = Float.NaN;
    private float answerStart;
    private float answerEnd;
    private boolean givenUp;
    private int constantInARow;
    private boolean resting;
    private boolean rested;
    private long restUntilNanos;
    private final LongSupplier clockNanos;

    public ModFogQuestion() {
        this(System::nanoTime);
    }

    /** @param clockNanos the time the rest is counted in, in nanoseconds */
    public ModFogQuestion(LongSupplier clockNanos) {
        this.clockNanos = clockNanos;
    }

    /**
     * Whether a terrain fog is the game's own for this far plane: vanilla's normal branch, from the far
     * plane less a tenth of it (4 to 64 blocks) to the far plane, computed as the game does.
     */
    public static boolean isGameOwn(float start, float end, float farPlane) {
        return end == farPlane && start == farPlane - Math.max(4.0F, Math.min(64.0F, farPlane / 10.0F));
    }

    /**
     * Whether a fog is to be asked about: a mod's by the edge of the game's terrain or closer, not the
     * game's own, where the LOD fog distance lies past the far plane, and unless a fog was given up.
     */
    public boolean asks(TerrainFogKind kind, float start, float end, float farPlane, float asked) {
        return (kind == TerrainFogKind.EDGE || kind == TerrainFogKind.MOD_THICK) && !givenUp && asked > farPlane
                && !isGameOwn(start, end, farPlane) && !(resting && clockNanos.getAsLong() < restUntilNanos);
    }

    /** Whether the answer kept serves this fog: the same fog found, far plane and distance asked. */
    public boolean kept(float start, float end, float farPlane, float asked) {
        return start == foundStart && end == foundEnd && farPlane == this.farPlane && asked == this.asked;
    }

    /** A question about the fog found at the far plane, asked at {@code asked} blocks. */
    public void ask(float start, float end, float farPlane, float asked) {
        foundStart = start;
        foundEnd = end;
        this.farPlane = farPlane;
        this.asked = asked;
    }

    /** The fog the setup gave at the distance asked. */
    public void answer(float start, float end) {
        answerStart = start;
        answerEnd = end;
    }

    /**
     * The fog the setup gave once asked again at the far plane.
     *
     * @return false when it is not the fog found: the mod's fog depends on how often it is asked (one
     * that eases toward a target at each call), and no fog is asked about again in the session. After
     * {@link #CONSTANT_ANSWERS_LIMIT} constant answers in a row, the answer still holds, and the
     * questions rest ({@link #REST_NANOS}).
     */
    public boolean settle(float start, float end) {
        if (start != foundStart || end != foundEnd) {
            givenUp = true;
            foundStart = Float.NaN;
            return false;
        }
        if (follows()) {
            constantInARow = 0;
            resting = false;
        } else if (resting || ++constantInARow >= CONSTANT_ANSWERS_LIMIT) {
            constantInARow = 0;
            resting = true;
            rested = true;
            restUntilNanos = clockNanos.getAsLong() + REST_NANOS;
        }
        return true;
    }

    public boolean givenUp() {
        return givenUp;
    }

    /** Whether the questions rested once in the session, after {@link #CONSTANT_ANSWERS_LIMIT} constant answers. */
    public boolean rested() {
        return rested;
    }

    /** Whether the fog of the answer kept follows the render distance: it came back elsewhere. */
    public boolean follows() {
        return answerStart != foundStart || answerEnd != foundEnd;
    }

    public float answerStart() {
        return answerStart;
    }

    public float answerEnd() {
        return answerEnd;
    }

    /** The fog of the last question, where it was found and how far it was asked: for the log. */
    public float foundStart() {
        return foundStart;
    }

    public float foundEnd() {
        return foundEnd;
    }

    public float asked() {
        return asked;
    }
}
