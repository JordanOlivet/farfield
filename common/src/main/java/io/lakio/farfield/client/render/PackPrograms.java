package io.lakio.farfield.client.render;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.world.LodWorld;
import io.lakio.farfield.platform.Services;
import net.minecraft.client.Minecraft;

/**
 * The LOD programs under a shader pack (ADR-113, ADR-119): the link to Iris,
 * the variants built with the pack's own code, again when its sources
 * change, and the pack's block id of each material. Render thread, but for
 * {@link #force}.
 */
final class PackPrograms {

    /**
     * The LOD distance under a shader pack (ADR-141): Photon rebuilds a
     * combined depth from the game's near plane (0.05) to the LODs' extent;
     * in float it reaches 1 past about 800,000 blocks, and its frames came
     * out black from 1,048,576 blocks (fine at 262,144, Fabric pack, 4K).
     */
    private static final int PACK_MAX_DISTANCE = 1 << 18;
    private boolean capLogged;

    /**
     * The LOD passes under a shader pack (ADR-113), null without Iris; the
     * shaded and plant variants linked with the pack's code, for
     * {@link #generation}.
     */
    private ShaderPackLink link;
    private int generation = -1;
    LodShader shaded;
    LodShader plain;
    LodShader plants;
    LodShader translucent;
    /** The pre-pass under a pack with a TAA jitter: its depth must match the jittered shaded pass. */
    LodShader depthSolid;
    LodShader depthOnly;
    /** The pack generation whose TAA jitter did not build: its programs go without it. */
    private int generationWithoutTaa = -1;
    /**
     * Under a pack's DH contract (ADR-119): its dh_terrain and dh_water linked
     * with the bridge (dh_bridge.vert, dh_bridge.frag), for {@link #dhGeneration}.
     */
    LodShader dhOpaque;
    LodShader dhTranslucent;
    private int dhGeneration = -1;
    /** A contract was forced before the pack link existed: load the pack again once it does. */
    private boolean pendingReload;
    /** Per material, the shader pack's block id (Voxy's customId), for the pack's snippets. */
    private GlBuffer ids;
    private int idsCount = -1;
    private int idsGeneration = -1;
    private int[] idsScratch = new int[0];

    /** Finds Iris, once, as the renderer starts. */
    void create() {
        link = createPackLink();
        if (link != null && pendingReload) {
            // A contract forced before the renderer started: the pack loads again with it.
            pendingReload = false;
            Minecraft.getInstance().execute(link::reloadPack);
        }
    }

    /** The link to Iris, null without it. */
    ShaderPackLink link() {
        return link;
    }

    /** Whether a pack's DH contract is followed now. */
    boolean followsDh() {
        return link != null && link.mode() == ShaderPackLink.DH;
    }

    /** {@code distance} in blocks, or the most LODs under a pack are drawn to ({@link #PACK_MAX_DISTANCE}). */
    int capped(int distance) {
        if (link == null || link.mode() != ShaderPackLink.VOXY && link.mode() != ShaderPackLink.DH
                || distance <= PACK_MAX_DISTANCE) {
            return distance;
        }
        if (!capLogged) {
            capLogged = true;
            Farfield.LOG.info("Shader pack LODs: drawn to {} blocks, not {}: past about 800,000 blocks a pack's"
                    + " combined depth (Photon's, near plane 0.05) holds nothing and draws black (ADR-141)",
                    PACK_MAX_DISTANCE, distance);
        }
        return PACK_MAX_DISTANCE;
    }

    /** The buffer of the pack's block ids, one per material ({@link #updateIds}). */
    int idsBufferId() {
        return ids.id();
    }

    /** Iris, or Oculus, its Forge port for Minecraft 1.20.1: the same classes under another mod id. */
    private static boolean irisLoaded() {
        return Services.PLATFORM.isModLoaded("iris") || Services.PLATFORM.isModLoaded("oculus");
    }

    /** The shader pack path over Iris (ADR-113), or null without Iris or with Voxy itself. */
    private static ShaderPackLink createPackLink() {
        if (!irisLoaded() || Services.PLATFORM.isModLoaded("voxy")) {
            return null;
        }
        try {
            ShaderPackLink link = (ShaderPackLink) Class.forName("io.lakio.farfield.client.render.iris.IrisLink")
                    .getConstructor(int[].class).newInstance((Object) new int[]{LodShader.ATLAS_UNIT, LodShader.LIGHTMAP_UNIT, LodShader.GAME_DEPTH_UNIT});
            Farfield.LOG.info("Shader pack LODs: Iris found, the packs' Voxy or Distant Horizons contract is read");
            return link;
        } catch (ReflectiveOperationException | LinkageError e) {
            Farfield.LOG.warn("Shader pack LODs off: this Iris does not fit ({})", e.toString());
            return null;
        }
    }

    /** The variants linked with the pack's code, built again when the pack's sources change. */
    boolean packShaders() {
        if (generation == link.generation() && shaded != null) {
            return true;
        }
        closePackShaders();
        generation = link.generation();
        String parameters = GlProgram.resource("voxy_parameters.glsl");
        String unit = link.opaqueUnit(parameters);
        if (unit == null) {
            return false;
        }
        String opaqueName = "the shader pack's voxy_opaque";
        String vertex = generationWithoutTaa == generation ? null : link.vertexUnit();
        String taa = vertex != null ? "#define VOXY_TAA\n" : "";
        try {
            shaded = new LodShader("#define EARLY_Z\n#define VOXY\n" + taa, vertex, unit, opaqueName);
            plain = new LodShader("#define VOXY\n" + taa, vertex, unit, opaqueName);
            plants = new LodShader("#define PLANTS\n#define VOXY\n" + taa, vertex, unit, opaqueName);
            if (vertex != null) {
                depthSolid = new LodShader("#define DEPTH_ONLY\n#define SOLID\n" + taa, vertex, null, "the shader pack's taaOffset");
                depthOnly = new LodShader("#define DEPTH_ONLY\n" + taa, vertex, null, "the shader pack's taaOffset");
            }
            for (LodShader s : new LodShader[]{shaded, plain, plants, depthSolid, depthOnly}) {
                if (s != null) {
                    link.attach(s.program.id(), "farfield_lod", false);
                }
            }
        } catch (RuntimeException e) {
            if (vertex != null) {
                // The jitter is the least of it: the LODs without it rather than none.
                Farfield.LOG.warn("Shader pack LODs: built again without the pack's taaOffset ({})",
                        e.getMessage().lines().findFirst().orElse(""));
                closePackShaders();
                generationWithoutTaa = generation;
                return packShaders();
            }
            Farfield.LOG.error("Shader pack LODs: the pack's voxy_opaque does not build with the LOD shader", e);
            closePackShaders();
            link.fail("its voxy_opaque does not build with the LOD shader (" + e.getMessage().lines().findFirst().orElse("") + ")");
            return false;
        }
        // Without a translucent snippet that builds, the translucent LODs stay off; the opaque ones draw.
        String translucentUnit = link.translucentUnit(parameters);
        if (translucentUnit != null) {
            try {
                translucent = new LodShader("#define VOXY\n#define VOXY_TRANSLUCENT\n" + taa, vertex, translucentUnit,
                        "the shader pack's voxy_translucent");
                link.attach(translucent.program.id(), "farfield_lod_translucent", true);
            } catch (RuntimeException e) {
                Farfield.LOG.error("Shader pack LODs: the pack's voxy_translucent does not build with the LOD shader,"
                        + " translucent LODs off under it", e);
                translucent = null;
            }
        }
        Farfield.LOG.info("Shader pack LODs: programs built, translucent LODs {}, TAA jitter {}",
                translucent != null ? "on" : "off", vertex != null ? "on" : "off");
        return true;
    }

    /**
     * Forces a shader pack's LOD contract (/farfield debug shaderpack, not
     * saved) and loads the pack again so it takes effect: a pack shipping
     * both is then tested through its DH contract (ADR-119).
     *
     * @return the reply line
     */
    String force(int contract) {
        if (!irisLoaded() || io.lakio.farfield.compat.RivalLodMods.any()) {
            return "No shader pack path here (Iris missing, or another LOD mod installed).";
        }
        io.lakio.farfield.client.render.iris.PackContract.force(contract);
        if (link == null) {
            pendingReload = true;
            Farfield.LOG.info("Shader pack LODs: contract forced to {} by command, applied when the LOD renderer starts",
                    io.lakio.farfield.client.render.iris.PackContract.name(contract));
            return "Shader pack LOD contract forced: " + io.lakio.farfield.client.render.iris.PackContract.name(contract)
                    + " (not saved), applied when the LOD renderer starts.";
        }
        Farfield.LOG.info("Shader pack LODs: contract forced to {} by command, the pack loads again",
                io.lakio.farfield.client.render.iris.PackContract.name(contract));
        // Iris loads packs on the render thread; /farfield runs on the server thread in single player.
        Minecraft.getInstance().execute(link::reloadPack);
        return "Shader pack LOD contract forced: " + io.lakio.farfield.client.render.iris.PackContract.name(contract)
                + " (not saved). The pack loads again; the log names the contract followed.";
    }

    /** The pack's DH programs linked with the bridge, built again when the pack's sources change. */
    boolean dhShaders() {
        if (dhGeneration == link.generation() && dhOpaque != null) {
            return true;
        }
        closeDhShaders();
        dhGeneration = link.generation();
        String[] opaque = link.dhSources(false);
        if (opaque == null) {
            return false;
        }
        String bridgeVertex = GlProgram.resource("dh_bridge.vert");
        String bridgeFragment = GlProgram.resource("dh_bridge.frag");
        try {
            dhOpaque = new LodShader(new GlProgram("the shader pack's " + opaque[2] + " with the LOD bridge",
                    new String[]{opaque[0], bridgeVertex}, new String[]{opaque[1], bridgeFragment}), true);
            link.attach(dhOpaque.program.id(), "farfield_" + opaque[2], false);
        } catch (RuntimeException e) {
            Farfield.LOG.error("Shader pack LODs: the pack's {} does not build with the LOD bridge", opaque[2], e);
            closeDhShaders();
            link.fail("its " + opaque[2] + " does not build with the LOD bridge ("
                    + e.getMessage().lines().findFirst().orElse("") + ")");
            return false;
        }
        String[] water = link.dhSources(true);
        try {
            dhTranslucent = new LodShader(new GlProgram("the shader pack's " + water[2] + " with the LOD bridge",
                    new String[]{water[0], bridgeVertex}, new String[]{water[1], bridgeFragment}), true);
            link.attach(dhTranslucent.program.id(), "farfield_" + water[2] + "_translucent", true);
        } catch (RuntimeException e) {
            Farfield.LOG.error("Shader pack LODs: the pack's {} does not build with the LOD bridge,"
                    + " translucent LODs off under it", water[2], e);
            dhTranslucent = null;
        }
        Farfield.LOG.info("Shader pack LODs: DH programs built with the LOD bridge ({} and {}), translucent LODs {}",
                opaque[2], water[2], dhTranslucent != null ? "on" : "off");
        return true;
    }

    private void closeDhShaders() {
        for (LodShader s : new LodShader[]{dhOpaque, dhTranslucent}) {
            if (s != null) {
                link.detach(s.program.id());
                s.program.close();
            }
        }
        dhOpaque = dhTranslucent = null;
    }

    private void closePackShaders() {
        for (LodShader s : new LodShader[]{shaded, plain, plants, translucent, depthSolid, depthOnly}) {
            if (s != null) {
                link.detach(s.program.id());
                s.program.close();
            }
        }
        shaded = plain = plants = translucent = depthSolid = depthOnly = null;
    }

    /**
     * The shader pack path failed on something of the pack's or Iris's:
     * LODs off under this pack with the reason, never a crash of the game.
     */
    void failed(RuntimeException e) {
        Farfield.LOG.error("Shader pack LODs: failed under this pack", e);
        try {
            link.fail(e.toString());
        } catch (RuntimeException ignored) {
            // the reason is logged above
        }
    }

    /**
     * The pack's block id of every material, again when materials were added
     * or the pack changed: a few thousand map lookups, rarely.
     */
    void updateIds(LodWorld world) {
        int count = world == null ? 0 : world.blockStates().size();
        if (ids != null && count == idsCount && link.idsGeneration() == idsGeneration) {
            return;
        }
        if (idsScratch.length < Math.max(1, count)) {
            idsScratch = new int[Math.max(1024, Integer.highestOneBit(Math.max(1, count)) << 1)];
        }
        java.util.Arrays.fill(idsScratch, 0);
        int named = 0;
        for (int id = 0; id < count; id++) {
            String key = world.blockStates().key(id);
            int custom = key == null ? 0 : link.customId(io.lakio.farfield.lod.BlockKeys.state(key));
            idsScratch[id] = custom;
            if (custom != 0) {
                named++;
            }
        }
        long bytes = (long) idsScratch.length * 4;
        if (ids == null) {
            ids = new GlBuffer(bytes);
        } else if (ids.size() < bytes) {
            ids.grow(bytes, 0);
        }
        ids.upload(0, idsScratch);
        if (idsGeneration != link.idsGeneration()) {
            Farfield.LOG.info("Shader pack LODs: {} of {} materials have a block id of the pack", named, count);
        }
        idsCount = count;
        idsGeneration = link.idsGeneration();
    }
}
