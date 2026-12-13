package vorga.phazeclient.api.system.render;

import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.renderer.StagedVertexBuffer;

/** Optional Iris queries. Iris classes are only touched when the mod is actually loaded. */
public final class IrisCompat {
    private static final boolean LOADED = FabricLoader.getInstance().isModLoaded("iris");

    private IrisCompat() {}

    /**
     * Iris renders entities a second time from the sun's point of view. Geometry captured
     * there carries the shadow camera in its matrices and must never reach the main view.
     */
    public static boolean isShadowPass() {
        return LOADED && Api.isShadowPass();
    }

    public static boolean isShaderPackInUse() {
        return LOADED && Api.isShaderPackInUse();
    }

    /** Known Iris entity buffers are ordinary depth/lighting sources while shaders are disabled. */
    public static boolean isUnshadedEntityConsumer(Object consumers) {
        if (!LOADED || Api.isShaderPackInUse()) return false;
        // Iris 1.11 mixes into the vanilla buffer source directly on 26.3.
        return consumers instanceof StagedVertexBuffer;
    }

    private static final class Api {
        private static boolean isShadowPass() {
            return IrisApi.getInstance().isRenderingShadowPass();
        }

        private static boolean isShaderPackInUse() {
            return IrisApi.getInstance().isShaderPackInUse();
        }
    }
}
