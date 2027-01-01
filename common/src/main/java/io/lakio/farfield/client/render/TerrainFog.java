package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.core.render.FogHandOff;
import io.lakio.farfield.core.render.TerrainFogKind;
import io.lakio.farfield.lod.RenderSettings;
import io.lakio.farfield.platform.Services;
import net.minecraft.client.Camera;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
//? if <1.21.11 {
import com.mojang.blaze3d.systems.RenderSystem;
import io.lakio.farfield.core.render.ModFogQuestion;
//?}
//? if >=1.21.11 {
/*import io.lakio.farfield.compat.GameFog;
import net.minecraft.client.renderer.fog.FogData;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector4f;
*///?}

/**
 * Hand-off with vanilla terrain (ADR-011): while LODs are drawn, the game's
 * terrain fog (which fades near terrain into the sky just before the LODs
 * start, leaving a ring) moves out to the player's fog distance (ADR-034).
 * A dimension's thick fog (the Nether) moves out to its own distance, unless
 * set to vanilla; then, and in water, lava or powder snow, the LODs take the
 * game's fog (ADR-033). A boss bar's fog, which the game sets up as thick
 * fog, is not created while LODs are drawn ({@code BossHealthOverlayMixin},
 * ADR-179). The fog of blindness and darkness is kept, and the LODs take it (ADR-198).
 *
 * <p>Another mod's fog (ADR-181): one that still ends in the last tenth
 * before the far plane hides the edge of the game's terrain, as the game's
 * does, and moves out the same way; one that ends closer is a thicker air
 * the mod wants (a storm, a swamp), and the LODs take it as it is. But for
 * a mod known to set its fog as shares of the render distance (ADR-192): its
 * fog goes to the same shares of the LOD fog distance, on the game's terrain
 * and on the LODs. On 26.1 and later that mod writes its fog at the end of
 * the game's setup, after the hand-off, which looks again at the setup's
 * return ({@code afterSetupReturn}).
 *
 * <p>Minecraft 1.20.1 and 1.21.1 ({@link #afterSetup}): the fog is the shader
 * fog of {@code RenderSystem}; vanilla's normal branch ends it exactly at the
 * far plane, its thick branch at {@code min(far, 192) / 2}. There another
 * mod's fog, one that is not the game's own, is asked about first (ADR-196):
 * the game's setup runs once more with the LOD fog distance in the place of
 * the far plane. A fog that follows the render distance comes back further,
 * and the game's terrain and the LODs take that answer; a constant one comes
 * back the same and keeps the rule above. The answer is kept while the fog
 * found, the far plane and the distance asked do not change. The hand-off runs
 * once the game's call to its fog setup has returned
 * ({@code LevelRendererMixin}, ADR-183), so after every mod's change to that
 * fog: one made at the end of the setup, and one that sets a fog of its own
 * at its start and cancels the rest, which a hook inside the setup never saw.
 * Where the game asked for thick fog and a mod set one by the edge instead
 * (Nether Overworld's Nether), it moves out as the thick fog does (ADR-193).
 *
 * <p>Minecraft 1.21.11 and later ({@code afterEnvironment}): the fog is two
 * fogs, the ambience's (spherical: 0 to 1024 blocks in the Overworld, 768 in
 * heavy rain, 10 to 96 in the Nether) and the render distance's (cylindrical,
 * the last tenth before the far plane); both move out. The frame's fog data
 * itself is changed, once the game has filled it ({@code FogRendererMixin}),
 * not the values it uploads: Sodium reads that object for its own terrain
 * shader (ADR-170). The dimension's own thick fog is told by the fog distance
 * the game reads from the dimension's attributes, not by the data's values:
 * a mod that shortens the ambience fog of a dimension without thick fog (to
 * the render distance in the End, as BCLib does) is another mod's fog, with
 * the rule above, and not the Nether's (ADR-184). The fog the LODs read goes
 * to {@code GameFog}. A mod's fog that follows the render distance is not
 * asked about there: the game's setup is given the LOD fog's end in the place
 * of the render distance ({@code setupChunks}, ADR-197), so every mod's change
 * to the fog in that call follows the LODs, and the LODs take a fog a mod
 * wrote at the setup's return ({@code afterModsReturn}, 26.1 and later).
 */
public final class TerrainFog {

    private TerrainFog() {
    }

    private static final int MOVED_OUT = 1;
    private static final int MOD_THICK = 2;
    private static final int THICK_KEPT = 4;
    private static final int FLUID = 8;
    private static final int LEFT_ALONE = 16;
    private static final int SCALED = 32;
    private static final int OPENED_MOVED_OUT = 64;
    private static final int OPENED_KEPT = 128;
    private static final int FOLLOWED = 256;
    private static final int EFFECT_KEPT = 512;
    /** The outcomes already logged: each one once a session, with the fog it met. */
    private static int logged;

    /**
     * A mod that sets the terrain fog as shares of the render distance is installed (ADR-192): Fog, by
     * IMB11. Its fog is no thick air: it keeps its shares over the LOD fog distance.
     */
    private static final boolean SHARE_FOG_MOD = Services.PLATFORM.isModLoaded("fog");

    /** One line for each outcome met in a session: a hand-off that logs nothing cannot be checked. */
    private static void log(boolean followed, boolean opened, boolean scaled, boolean pushOut, boolean modThick,
                            boolean thick, boolean fluid, boolean effect, boolean thickAsked, float start, float end,
                            float farPlane, float movedStart, float movedEnd) {
        int outcome = followed ? FOLLOWED : scaled ? SCALED : opened ? (pushOut ? OPENED_MOVED_OUT : OPENED_KEPT)
                : pushOut ? MOVED_OUT : modThick ? MOD_THICK : thick ? THICK_KEPT : fluid ? FLUID
                : effect ? EFFECT_KEPT : LEFT_ALONE;
        if ((logged & outcome) != 0 || !LodRenderer.drawsBeyondVanilla()) {
            return;
        }
        logged |= outcome;
        Farfield.LOG.info("Terrain fog {}: the game's fog was {} to {} blocks, its far plane {} blocks{}",
                followed ? "taken as the game's setup gives it at the LOD fog distance, a mod's fog that"
                        + " follows the render distance (ADR-196), " + movedStart + " to " + movedEnd + " blocks"
                        : scaled ? "scaled to the LOD fog distance, a mod's set as shares of the render distance"
                        : opened && pushOut ? "moved out to the LOD thick fog distance, a mod's fog by the edge"
                        + " where the game asked for thick fog (ADR-193), " + movedStart + " to " + movedEnd
                        + " blocks"
                        : opened ? "kept at the vanilla thick fog distance and taken by the LODs, a mod's fog"
                        + " by the edge where the game asked for thick fog (ADR-193)"
                        : pushOut ? "moved out to the LOD fog distance, " + movedStart + " to " + movedEnd + " blocks"
                        : modThick ? "kept, thicker than the game's own, and taken by the LODs"
                        : thick ? "kept, the dimension's thick fog, and taken by the LODs"
                        : fluid ? "kept in a fluid and taken by the LODs"
                        : effect ? "kept under blindness or darkness and taken by the LODs (ADR-198)"
                        : "left alone",
                start, end, farPlane,
                thickAsked ? ", thick fog asked" : "");
    }

    //? if <1.21.11 {
    /** What the game's fog setup said of another mod's fog (ADR-196). */
    private static final ModFogQuestion QUESTION = new ModFogQuestion();
    // The question in flight, from afterSetup to afterAnswer: the fog's kind and the LOD fog distance.
    private static TerrainFogKind askedKind;
    private static int askedDistance;
    // The questions' first rest is logged, once a session.
    private static boolean loggedRest;
    // The questions asked since the last count logged, and when that was; the first is always logged.
    private static int questions;
    private static boolean counted;
    private static long countedAtNanos;
    private static final long COUNT_EVERY_NANOS = 10_000_000_000L;

    /**
     * The hand-off, once the game's call to its terrain fog setup has returned. Another mod's fog that is
     * not the game's own is asked about first (ADR-196): the caller then runs the setup at the distance
     * returned, calls {@link #answered}, runs it again at the far plane, which also puts the game's values
     * back, and calls {@link #afterAnswer}.
     *
     * @param farPlaneDistance the distance the game gave its terrain fog setup
     * @param shouldCreateFog  the game asked for thick fog (the dimension's, a boss bar's)
     * @return the distance to run the setup at, in the place of the far plane, or 0: nothing to ask
     */
    public static float afterSetup(Camera camera, float farPlaneDistance, boolean shouldCreateFog) {
        float start = RenderSystem.getShaderFogStart();
        float end = RenderSystem.getShaderFogEnd();
        boolean fluid = camera.getFluidInCamera() != FogType.NONE;
        boolean effect = camera.getEntity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
        TerrainFogKind kind = TerrainFogKind.of(start, end, farPlaneDistance, fluid, shouldCreateFog, effect);
        int distance = shouldCreateFog ? RenderSettings.thickFogDistance() : RenderSettings.fogDistance();
        boolean drawn = LodRenderer.drawsBeyondVanilla();
        boolean followed = false;
        // A fog set as shares of the render distance keeps its own rule (ADR-192).
        if (drawn && !SHARE_FOG_MOD) {
            float asked = FogHandOff.askedDistance(distance, LodRenderer.fogReach(), farPlaneDistance);
            if (QUESTION.asks(kind, start, end, farPlaneDistance, asked)) {
                if (!QUESTION.kept(start, end, farPlaneDistance, asked)) {
                    QUESTION.ask(start, end, farPlaneDistance, asked);
                    askedKind = kind;
                    askedDistance = distance;
                    return asked;
                }
                followed = QUESTION.follows();
            }
        }
        handOff(start, end, farPlaneDistance, shouldCreateFog, fluid, effect, kind, distance, drawn, followed);
        return 0;
    }

    /** The game's setup ran at the distance asked: its fog is the answer. */
    public static void answered() {
        QUESTION.answer(RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd());
    }

    /**
     * The game's setup ran again at the far plane: the answer is kept and handed off as the fog of this
     * frame, or the question is given up and the fog keeps the rule of its distances.
     */
    public static void afterAnswer(Camera camera, float farPlaneDistance, boolean shouldCreateFog) {
        float start = RenderSystem.getShaderFogStart();
        float end = RenderSystem.getShaderFogEnd();
        float foundStart = QUESTION.foundStart();
        float foundEnd = QUESTION.foundEnd();
        boolean steady = QUESTION.settle(start, end);
        count(foundStart, foundEnd, farPlaneDistance);
        if (!steady) {
            Farfield.LOG.info("Terrain fog: a mod's fog came back elsewhere once asked again at the far plane ({} to"
                    + " {} blocks, then {} to {}): it changes each time it is set up, so no fog is asked about"
                    + " again in this session, and it keeps the rule of its distances alone (ADR-196)",
                    foundStart, foundEnd, start, end);
            // Given up: this asks nothing, and reads the fog the setup left.
            afterSetup(camera, farPlaneDistance, shouldCreateFog);
            return;
        }
        if (QUESTION.rested() && !loggedRest) {
            loggedRest = true;
            Farfield.LOG.info("Terrain fog: a mod's fog changed at each of the last {} questions and came back the"
                    + " same each time: it does not follow the render distance and keeps the rule of its distances,"
                    + " and while it answers so, a fog is asked about once a second at most (ADR-196)",
                    ModFogQuestion.CONSTANT_ANSWERS_LIMIT);
        }
        // Asked only of a mod's fog by the edge or closer, so out of any fluid and without an effect.
        handOff(start, end, farPlaneDistance, shouldCreateFog, false, false, askedKind, askedDistance, true,
                QUESTION.follows());
    }

    /**
     * The questions asked: the first one of a session, then a count every 10 s with the performance logs
     * on, since a fog that changes every frame (a dusk) asks once a frame.
     */
    private static void count(float foundStart, float foundEnd, float farPlaneDistance) {
        questions++;
        long now = System.nanoTime();
        if (counted && (!RenderSettings.performanceLogs() || now - countedAtNanos < COUNT_EVERY_NANOS)) {
            return;
        }
        Farfield.LOG.info("Terrain fog questions: {} since the last count; the last, {} to {} blocks at a far plane"
                + " of {}, came back {} to {} blocks at {} ({})", questions, foundStart, foundEnd, farPlaneDistance,
                QUESTION.answerStart(), QUESTION.answerEnd(), QUESTION.asked(),
                QUESTION.givenUp() ? "given up" : QUESTION.follows() ? "follows the render distance" : "constant");
        questions = 0;
        counted = true;
        countedAtNanos = now;
    }

    private static void handOff(float start, float end, float farPlaneDistance, boolean shouldCreateFog,
                                boolean fluid, boolean effect, TerrainFogKind kind, int distance, boolean drawn,
                                boolean followed) {
        boolean thick = kind == TerrainFogKind.THICK || kind == TerrainFogKind.THICK_OPENED;
        boolean normal = kind == TerrainFogKind.EDGE;
        boolean modThick = kind == TerrainFogKind.MOD_THICK;
        boolean pushOut = !followed && (normal || (thick && distance != RenderConfig.FOG_VANILLA)) && drawn;
        boolean scaled = modThick && SHARE_FOG_MOD && drawn;
        if (followed) {
            RenderSystem.setShaderFogStart(FogHandOff.followedStart(QUESTION.answerStart(), distance));
            RenderSystem.setShaderFogEnd(FogHandOff.followedEnd(QUESTION.answerEnd(), distance));
        } else if (pushOut) {
            double reach = LodRenderer.fogReach();
            RenderSystem.setShaderFogStart(FogHandOff.movedStart(distance, reach, farPlaneDistance, normal));
            RenderSystem.setShaderFogEnd(FogHandOff.movedEnd(distance, reach, farPlaneDistance));
        } else if (scaled) {
            double reach = LodRenderer.fogReach();
            RenderSystem.setShaderFogStart(FogHandOff.scaledStart(start, end, farPlaneDistance, distance, reach));
            RenderSystem.setShaderFogEnd(FogHandOff.scaledEnd(end, farPlaneDistance, distance, reach));
        }
        // A fog that follows the render distance keeps its shape: the LODs take the game's fog as it is.
        LodRenderer.setFogState(pushOut || scaled, followed || kind.takenByLods(pushOut || scaled), shouldCreateFog);
        log(followed, kind == TerrainFogKind.THICK_OPENED, scaled, pushOut, modThick, thick, fluid, effect,
                shouldCreateFog, start, end, farPlaneDistance, RenderSystem.getShaderFogStart(),
                RenderSystem.getShaderFogEnd());
    }
    //?}

    //? if >=1.21.11 {
    /*// What afterEnvironment left for afterSetupReturn: the render distance's fog it wrote, the far plane
    // it met, and whether it moved a normal fog out.
    private static float leftStart;
    private static float leftEnd;
    private static float metFarPlane;
    private static boolean movedNormal;

    // What afterEnvironment left for afterModsReturn, on 26.1 and later: the ambience fog it wrote, and
    // whether the dimension has thick fog.
    private static float leftAmbienceStart;
    private static float leftAmbienceEnd;
    private static boolean metThick;

    // The render distance the game gave its fog setup, and the one Farfield gave it in its place, in
    // chunks: the same when the fog does not move out with the LODs (ADR-197).
    private static int gameChunks;
    private static int givenChunks;
    private static boolean loggedGiven;

    // The render distance, in chunks, the game's fog setup is given (ADR-197). While the LODs are drawn,
    // in open air and without blindness or darkness, the end of the fog moved out with them: every mod's
    // change to the fog in that setup reads it, so a fog that follows the render distance comes out at
    // the LOD fog distance and a constant one comes out the same. The game's own elsewhere, and while a
    // mod sets its fog as shares of the render distance (ADR-192): that mod's fog is scaled instead.
    public static int setupChunks(Camera camera, int chunks, float partialTick) {
        gameChunks = chunks;
        givenChunks = chunks;
        if (SHARE_FOG_MOD || !LodRenderer.drawsBeyondVanilla() || camera.getFluidInCamera() != FogType.NONE
                || camera.entity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) {
            return chunks;
        }
        boolean thick = camera.attributeProbe().getValue(EnvironmentAttributes.FOG_END_DISTANCE, partialTick)
                < FogHandOff.THICK_AMBIENCE_END;
        int distance = thick ? RenderSettings.thickFogDistance() : RenderSettings.fogDistance();
        givenChunks = FogHandOff.setupChunks(chunks, distance, LodRenderer.fogReach());
        if (!loggedGiven && givenChunks != chunks) {
            loggedGiven = true;
            Farfield.LOG.info("Terrain fog setup given {} chunks in the place of the render distance's {}, so a"
                    + " mod's fog that follows the render distance comes out at the LOD fog distance (ADR-197)",
                    givenChunks, chunks);
        }
        return givenChunks;
    }

    // The render distance the fog's color is computed from: the game's own (ADR-197).
    public static int colorChunks(int chunks) {
        return chunks == givenChunks ? gameChunks : chunks;
    }

    // data: the frame's fog, the ambience's and the render distance's filled in by the game (and by the
    // mods that change the ambience's as the game fills it); color: its color.
    public static void afterEnvironment(Camera camera, FogData data, float partialTick, Vector4f color) {
        float farPlane = data.renderDistanceEnd;
        if (givenChunks != gameChunks) {
            // The setup was given the LOD fog distance (ADR-197): the game's own render distance fog, and
            // its sky's, as the game's render distance makes them.
            farPlane = gameChunks * 16f;
            data.renderDistanceStart = FogHandOff.gameStart(farPlane);
            data.renderDistanceEnd = farPlane;
            data.skyEnd = Math.min(data.skyEnd, farPlane);
        }
        float start = data.environmentalStart;
        float end = data.environmentalEnd;
        boolean fluid = camera.getFluidInCamera() != FogType.NONE;
        boolean effect = camera.entity() instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));
        boolean open = !fluid && !effect;
        // The dimension's own fog distance, as the game reads it before any mod.
        boolean thickDimension = camera.attributeProbe().getValue(EnvironmentAttributes.FOG_END_DISTANCE, partialTick)
                < FogHandOff.THICK_AMBIENCE_END;
        boolean thick = open && thickDimension;
        // A mod shortened the ambience fog: by the edge of the game's terrain or of the distance the setup was
        // given it is the edge's fog, closer its own thick air.
        boolean modThick = open && !thick && FogHandOff.isModThickAmbience(end, farPlane,
                givenChunks != gameChunks ? givenChunks * 16f : farPlane);
        boolean normal = open && !thick && !modThick;
        int distance = thick ? RenderSettings.thickFogDistance() : RenderSettings.fogDistance();
        boolean pushOut = (normal || (thick && distance != RenderConfig.FOG_VANILLA))
                && LodRenderer.drawsBeyondVanilla();
        if (pushOut) {
            double reach = LodRenderer.fogReach();
            data.environmentalStart = FogHandOff.movedStart(distance, reach, farPlane, normal);
            data.environmentalEnd = FogHandOff.movedEnd(distance, reach, farPlane);
            data.renderDistanceStart = data.environmentalStart;
            data.renderDistanceEnd = data.environmentalEnd;
        }
        leftStart = data.renderDistanceStart;
        leftEnd = data.renderDistanceEnd;
        metFarPlane = farPlane;
        movedNormal = pushOut && normal;
        leftAmbienceStart = data.environmentalStart;
        leftAmbienceEnd = data.environmentalEnd;
        metThick = thick;
        LodRenderer.setFogState(pushOut, fluid || effect || modThick || (thick && !pushOut), thickDimension);
        GameFog.set(data.environmentalStart, data.environmentalEnd, color.x(), color.y(), color.z(), color.w());
        log(false, false, false, pushOut, modThick, thick, fluid, effect, false, start, end, farPlane,
                data.environmentalStart, data.environmentalEnd);
    }
    *///?}

    //? if >=26.1 {
    /*private static boolean loggedWritten;

    // Once every hook of the game's fog setup has run, those of the default order included (ADR-197). A
    // mod that wrote the ambience fog there, after the hand-off, wrote it from the distance the setup was
    // given: the game's terrain has that fog, a constant one or one that follows the render distance, and
    // the LODs take it as it is.
    public static void afterModsReturn(FogData data) {
        if (givenChunks == gameChunks
                || (data.environmentalStart == leftAmbienceStart && data.environmentalEnd == leftAmbienceEnd)) {
            return;
        }
        LodRenderer.setFogState(false, true, metThick);
        GameFog.set(data.environmentalStart, data.environmentalEnd,
                data.color.x(), data.color.y(), data.color.z(), data.color.w());
        if (!loggedWritten) {
            loggedWritten = true;
            Farfield.LOG.info("Terrain fog written by a mod at the end of the game's setup, from the LOD fog"
                    + " distance, and taken by the LODs (ADR-197): {} to {} blocks, where the hand-off left {} to"
                    + " {}", data.environmentalStart, data.environmentalEnd, leftAmbienceStart, leftAmbienceEnd);
        }
    }

    // Once the game's fog setup has filled its data, so after a mod that writes the render distance's
    // fog and the color at the end of that setup, as shares of the render distance (ADR-192): its fog
    // keeps its shares over the LOD fog distance, and the LODs take it with its color. Every fog it
    // writes is scaled, one ending by the edge of the game's terrain too, so its start does not jump
    // when its rain brings the end under the last tenth.
    public static void afterSetupReturn(FogData data) {
        boolean moved = movedNormal;
        // Read once: a later call whose first hook did not run must not take this frame's fog.
        movedNormal = false;
        float start = data.renderDistanceStart;
        float end = data.renderDistanceEnd;
        if (!SHARE_FOG_MOD || !moved || (start == leftStart && end == leftEnd)) {
            return;
        }
        int distance = RenderSettings.fogDistance();
        double reach = LodRenderer.fogReach();
        data.renderDistanceStart = FogHandOff.scaledStart(start, end, metFarPlane, distance, reach);
        data.renderDistanceEnd = FogHandOff.scaledEnd(end, metFarPlane, distance, reach);
        GameFog.set(data.renderDistanceStart, data.renderDistanceEnd,
                data.color.x(), data.color.y(), data.color.z(), data.color.w());
        log(false, false, true, true, false, false, false, false, false, start, end, metFarPlane,
                data.renderDistanceStart, data.renderDistanceEnd);
    }
    *///?}
}
