package io.lakio.farfield.client.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import io.lakio.farfield.Farfield;
import io.lakio.farfield.api.internal.ClientApiState;
import io.lakio.farfield.compat.GlCompat;
import io.lakio.farfield.core.config.RenderConfig;
import io.lakio.farfield.core.render.LodDepthMath;
import io.lakio.farfield.lod.RenderSettings;
import io.lakio.farfield.platform.Services;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

import java.util.Set;

import static org.lwjgl.opengl.GL46C.*;

/**
 * The LOD depth kept for other mods (ADR-173, {@code FarfieldClientApi}):
 * after the opaque LODs drew into the main target and before its depth is
 * cleared for the game's terrain, a copy of that depth and the matrix that
 * reads it. The copy also goes back into the game's own depth at the end of
 * the level, for the mods that read that one (ADR-181, {@link LodDepthStamp}).
 * Nothing is copied until a mod asked for it or the player's setting says so.
 */
final class LodDepthShare {

    private final float[] projection = new float[16];
    private final float[] view = new float[16];
    private final float[] inverse = new float[16];

    private int texture;
    private int width;
    private int height;
    private int format;
    private boolean failed;
    private boolean checked;
    private int loggedConsumers;
    /** The view distance last logged: logged again once it moved by a quarter (ADR-174). */
    private double loggedExtent;

    /**
     * Mods known to read the game's depth after the level without knowing of
     * the LODs (ADR-181): with one installed, the LODs' depth is written into
     * the game's own as if it had asked. Living Horizons: its light and haze
     * pass took the LODs for sky.
     */
    private static final String[] KNOWN_DEPTH_READERS = {"livinghorizons"};

    private final LodDepthStamp stamp = new LodDepthStamp();
    /** Why the depth is written into the game's own, as last logged; null: it is not. */
    private String gameDepthReason;
    private String knownReaders;
    /** This frame's LOD depth was kept, with the planes it was drawn over. */
    private boolean captured;
    private float capturedNear;
    private float capturedFar;
    private boolean stampLogged;

    /** At the start of the level's frame: nothing to read until the LODs drew. */
    void beginFrame() {
        ClientApiState.clear();
        captured = false;
    }

    /**
     * At the end of the level: the LODs' depth into the game's own (ADR-181),
     * for the passes that read it next.
     */
    void endOfLevel() {
        if (!captured) {
            return;
        }
        captured = false;
        if (gameDepthReason != null && stamp.draw(texture, projection, view, capturedNear, capturedFar)
                && !stampLogged) {
            stampLogged = true;
            Farfield.LOG.info("LOD depth written into the game's depth at the end of the level ({})", gameDepthReason);
        }
    }

    /**
     * Whether the LODs' depth goes into the game's own this frame (ADR-181):
     * the player's setting, or on automatic a mod that asked or a known
     * reader installed. Logged when it changes.
     */
    private boolean gameDepthWanted() {
        int setting = RenderSettings.modDepth();
        String reason = null;
        if (setting == RenderConfig.MOD_DEPTH_ON) {
            reason = "the setting is on";
        } else if (setting == RenderConfig.MOD_DEPTH_AUTO) {
            Set<String> asked = ClientApiState.gameDepthConsumers();
            if (!asked.isEmpty()) {
                reason = "asked by " + String.join(", ", asked);
            } else if (!knownReaders().isEmpty()) {
                reason = "for " + knownReaders;
            }
        }
        if (!java.util.Objects.equals(reason, gameDepthReason)) {
            gameDepthReason = reason;
            stampLogged = false;
            Farfield.LOG.info(reason == null ? "LOD depth for other mods off" : "LOD depth for other mods on: {}", reason);
        }
        return reason != null;
    }

    /** The known readers installed, read once. */
    private String knownReaders() {
        if (knownReaders == null) {
            StringBuilder found = new StringBuilder();
            for (String mod : KNOWN_DEPTH_READERS) {
                if (Services.PLATFORM.isModLoaded(mod)) {
                    found.append(found.length() == 0 ? "" : ", ").append(mod);
                }
            }
            knownReaders = found.toString();
        }
        return knownReaders;
    }

    /**
     * After the opaque LODs drew into the main target, before its depth is
     * cleared. The depth there is the LODs' own (near and far below).
     */
    void capture(Matrix4f projectionMatrix, Matrix4f viewRotation, float near, float far, double extent) {
        Set<String> consumers = ClientApiState.consumers();
        boolean gameDepth = gameDepthWanted();
        if (consumers.isEmpty() && !gameDepth || failed || extent <= 0) {
            return; // extent 0: no LOD drawn yet, the frame stays inactive
        }
        if (consumers.size() != loggedConsumers) {
            loggedConsumers = consumers.size();
            Farfield.LOG.info("LOD depth shared with {} (Farfield client API)", String.join(", ", consumers));
        }
        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        int source = GlCompat.mainDepthTexture();
        if (!ensureTexture(source, main.width, main.height)) {
            return;
        }
        boolean first = !checked;
        if (first) {
            drainErrors();
        }
        glCopyImageSubData(source, GL_TEXTURE_2D, 0, 0, 0, 0, texture, GL_TEXTURE_2D, 0, 0, 0, 0,
                width, height, 1);
        if (first) {
            int error = glGetError();
            checked = true;
            if (error != GL_NO_ERROR) {
                fail("copying the depth failed (GL error 0x" + Integer.toHexString(error) + ")");
                return;
            }
            Farfield.LOG.info("LOD depth shared: {}x{}, depth format 0x{}", width, height, Integer.toHexString(format));
        }
        projectionMatrix.get(projection);
        viewRotation.get(view);
        capturedNear = near;
        capturedFar = far;
        captured = true;
        if (consumers.isEmpty() || !LodDepthMath.inverseViewProjection(projection, view, near, far, inverse)) {
            return;
        }
        // The LODs draw with OpenGL's default clip range and depth 1 far, on every version (ADR-171).
        ClientApiState.publish(texture, false, false, inverse, (float) extent);
        if (Math.abs(extent - loggedExtent) > loggedExtent / 4) {
            loggedExtent = extent;
            Farfield.LOG.info("LOD depth shared: view distance {} blocks", Math.round(extent));
        }
    }

    private boolean ensureTexture(int source, int w, int h) {
        if (texture != 0 && w == width && h == height) {
            return true;
        }
        GLCapabilities caps = GL.getCapabilities();
        if (caps.glCopyImageSubData == 0L || caps.glGetTextureLevelParameteriv == 0L) {
            fail("the driver has no image copy or texture query");
            return false;
        }
        if (texture != 0) {
            glDeleteTextures(texture);
            texture = 0;
        }
        format = sizedDepthFormat(source);
        if (format == 0) {
            fail("the game's depth format is unknown");
            return false;
        }
        texture = glCreateTextures(GL_TEXTURE_2D);
        glTextureStorage2D(texture, 1, format, w, h);
        glTextureParameteri(texture, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTextureParameteri(texture, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTextureParameteri(texture, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTextureParameteri(texture, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTextureParameteri(texture, GL_TEXTURE_COMPARE_MODE, GL_NONE);
        width = w;
        height = h;
        checked = false;
        return true;
    }

    /** The game's depth texture's sized format: the copy needs the same one. */
    private static int sizedDepthFormat(int source) {
        int internal = glGetTextureLevelParameteri(source, 0, GL_TEXTURE_INTERNAL_FORMAT);
        switch (internal) {
            case GL_DEPTH_COMPONENT16, GL_DEPTH_COMPONENT24, GL_DEPTH_COMPONENT32, GL_DEPTH_COMPONENT32F,
                 GL_DEPTH24_STENCIL8, GL_DEPTH32F_STENCIL8 -> {
                return internal;
            }
            default -> {
            }
        }
        // An unsized format: the driver's choice, read from its sizes.
        int depthBits = glGetTextureLevelParameteri(source, 0, GL_TEXTURE_DEPTH_SIZE);
        int stencilBits = glGetTextureLevelParameteri(source, 0, GL_TEXTURE_STENCIL_SIZE);
        boolean floating = glGetTextureLevelParameteri(source, 0, GL_TEXTURE_DEPTH_TYPE) == GL_FLOAT;
        if (stencilBits > 0) {
            return floating ? GL_DEPTH32F_STENCIL8 : GL_DEPTH24_STENCIL8;
        }
        if (floating) {
            return GL_DEPTH_COMPONENT32F;
        }
        return switch (depthBits) {
            case 16 -> GL_DEPTH_COMPONENT16;
            case 24 -> GL_DEPTH_COMPONENT24;
            case 32 -> GL_DEPTH_COMPONENT32;
            default -> 0;
        };
    }

    private void fail(String why) {
        failed = true;
        ClientApiState.clear();
        if (texture != 0) {
            glDeleteTextures(texture);
            texture = 0;
        }
        Farfield.LOG.warn("LOD depth not shared: {}", why);
    }

    private static void drainErrors() {
        for (int i = 0; i < 16 && glGetError() != GL_NO_ERROR; i++) {
            // others' errors, not ours
        }
    }
}
