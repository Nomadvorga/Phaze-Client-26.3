package vorga.phazeclient.mixins;

import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class PhazeMixinPlugin implements IMixinConfigPlugin {

    private static final boolean SODIUM_LOADED =
            FabricLoader.getInstance().isModLoaded("sodium");

    private static final boolean IRIS_LOADED =
            FabricLoader.getInstance().isModLoaded("iris");

    private static final boolean SCREENCOPY_MOD_LOADED =
            FabricLoader.getInstance().isModLoaded("screencopy");

    private static final boolean REESES_LOADED =
            FabricLoader.getInstance().isModLoaded("reeses-sodium-options");

    private static final Set<String> VANILLA_ONLY = Set.of(
            "vorga.phazeclient.mixins.CosmeticsBufferBuilderAccessor",
            "vorga.phazeclient.mixins.CosmeticsBufferBuilderMixin",
            "vorga.phazeclient.mixins.WorldRendererChunkAnimatorMixin"
    );

    private static final Set<String> SODIUM_ONLY = Set.of(
            "vorga.phazeclient.mixins.sodium.DefaultFluidRendererWorldColorMixin",
            "vorga.phazeclient.mixins.sodium.DefaultChunkRendererChunkAnimatorMixin",
            "vorga.phazeclient.mixins.sodium.RenderSystemSectionAnimBufferMixin",
            "vorga.phazeclient.mixins.sodium.SodiumFlatButtonCursorMixin",
            "vorga.phazeclient.mixins.sodium.SodiumControlElementCursorMixin",
            "vorga.phazeclient.mixins.sodium.SodiumCenteredFlatWidgetCursorMixin",
            "vorga.phazeclient.mixins.sodium.SodiumSliderDragCursorMixin",
            "vorga.phazeclient.mixins.sodium.ReesesSearchFieldCursorMixin",
            "vorga.phazeclient.mixins.sodium.ReesesWidgetCursorMixin",
            "vorga.phazeclient.mixins.sodium.ReesesSliderDragCursorMixin"
    );

    private static final Set<String> REESES_ONLY = Set.of(
            "vorga.phazeclient.mixins.sodium.ReesesSearchFieldCursorMixin",
            "vorga.phazeclient.mixins.sodium.ReesesWidgetCursorMixin",
            "vorga.phazeclient.mixins.sodium.ReesesSliderDragCursorMixin"
    );

    private static final Set<String> IRIS_ONLY = Set.of(
            "vorga.phazeclient.mixins.iris.IrisGlShaderSourcePatchMixin",
            "vorga.phazeclient.mixins.iris.IrisElementWidgetCursorMixin",
            "vorga.phazeclient.mixins.iris.IrisSkyColorUniformMixin",
            "vorga.phazeclient.mixins.iris.IrisProgramWorldColorMixin",
            "vorga.phazeclient.mixins.iris.IrisExtendedShaderChunkAnimatorMixin",
            "vorga.phazeclient.mixins.iris.IrisShaderCreatorWorldColorMixin"
    );

    private static final Set<String> SKIP_IF_SCREENCOPY_MOD = Set.of(
            "vorga.phazeclient.mixins.ScreenshotRecorderScreencopyMixin"
    );

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (SODIUM_LOADED && VANILLA_ONLY.contains(mixinClassName)) {
            return skip(targetClassName, mixinClassName, "Sodium replaces vanilla renderer");
        }
        if (!SODIUM_LOADED && SODIUM_ONLY.contains(mixinClassName)) {
            return skip(targetClassName, mixinClassName, "Sodium absent");
        }
        if (!IRIS_LOADED && IRIS_ONLY.contains(mixinClassName)) {
            return skip(targetClassName, mixinClassName, "Iris absent");
        }
        if (!REESES_LOADED && REESES_ONLY.contains(mixinClassName)) {
            return false;
        }
        if (SCREENCOPY_MOD_LOADED && SKIP_IF_SCREENCOPY_MOD.contains(mixinClassName)) {
            return skip(targetClassName, mixinClassName, "standalone screencopy owns this hook");
        }
        return true;
    }

    private static boolean skip(String target, String mixin, String reason) {
        vorga.phazeclient.api.system.logging.FullLog.mixinSetup("SKIPPED " + mixin + " -> " + target + " reason=" + reason);
        return false;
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
        vorga.phazeclient.api.system.logging.FullLog.mixinSetup("APPLY_BEGIN " + mixinClassName + " -> " + targetClassName);
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
        int methods = vorga.phazeclient.api.system.logging.MixinLogTransformer.instrument(targetClass, mixinClassName);
        vorga.phazeclient.api.system.logging.FullLog.mixinSetup("APPLIED_OK " + mixinClassName + " -> "
                + targetClassName + " tracedMethods=" + methods);
    }
}
