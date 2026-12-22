package vorga.phazeclient.api.system.render;

import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.renderer.StagedVertexBuffer;

public final class IrisCompat {
    private static final boolean LOADED = FabricLoader.getInstance().isModLoaded("iris");

    private IrisCompat() {}

    public static boolean isShadowPass() {
        return LOADED && Api.isShadowPass();
    }

    public static boolean isShaderPackInUse() {
        return LOADED && Api.isShaderPackInUse();
    }

    public static boolean isUnshadedEntityConsumer(Object consumers) {
        if (!LOADED || Api.isShaderPackInUse()) return false;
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
