package io.lakio.farfield.mixin.iris;

import io.lakio.farfield.Farfield;
import io.lakio.farfield.core.shader.IrisApiFit;
import org.objectweb.asm.tree.ClassNode;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Applies the Iris mixins (shader packs, ADR-113) only when Iris is
 * installed, has the API they are compiled against, and no other LOD mod is
 * (ADR-167): Voxy and Distant Horizons hook the same contracts into Iris
 * themselves.
 */
public final class IrisMixinPlugin implements IMixinConfigPlugin {

    private static final boolean IRIS = present("net/irisshaders/iris/Iris.class");
    private static final String MISSING = IRIS ? IrisApiFit.missing(IrisMixinPlugin::present) : null;
    private static final boolean APPLY = IRIS && MISSING == null
            && !io.lakio.farfield.compat.RivalLodMods.any();

    private static boolean present(String resource) {
        return IrisMixinPlugin.class.getClassLoader().getResource(resource) != null;
    }

    @Override
    public void onLoad(String mixinPackage) {
        if (MISSING != null) {
            LoggerFactory.getLogger(Farfield.MOD_NAME).warn(
                    "Shader pack hooks not applied: this Iris lacks {}, its API is newer than the one Farfield supports",
                    MISSING);
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return APPLY;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
