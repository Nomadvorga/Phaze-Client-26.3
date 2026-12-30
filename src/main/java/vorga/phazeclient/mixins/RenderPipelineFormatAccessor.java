package vorga.phazeclient.mixins;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;
@Mixin(RenderPipeline.class)
public interface RenderPipelineFormatAccessor {
    @Invoker("getVertexFormatBinding") VertexFormat phaze$getDeclaredFormatBinding(int binding);
}
