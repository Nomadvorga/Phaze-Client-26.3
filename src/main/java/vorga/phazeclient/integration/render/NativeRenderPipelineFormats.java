package vorga.phazeclient.integration.render;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import vorga.phazeclient.mixins.RenderPipelineFormatAccessor;
import com.mojang.renderpearl.api.vertex.VertexFormat;

/** Convenience operations stay outside the pure accessor interface required by Mixin. */
public final class NativeRenderPipelineFormats {
    private NativeRenderPipelineFormats() {}
    public static VertexFormat declaredFormat(RenderPipeline pipeline) {
        return ((RenderPipelineFormatAccessor) (Object) pipeline).phaze$getDeclaredFormatBinding(0);
    }
}
