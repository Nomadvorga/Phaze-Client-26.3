package vorga.phazeclient.mixins;

import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import java.util.Map;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.base.util.shader.WorldColorChunkShaderPatcher;
import vorga.phazeclient.implement.chunkanimator.SodiumSectionAnimBuffer;

@Mixin(RenderPipeline.Builder.class)
public abstract class RenderPipelineBuilderWorldColorMixin {
    @Shadow @Final private Map<ShaderType, Identifier> shaders;

    @Shadow
    public abstract RenderPipeline.Builder withBindGroupLayout(BindGroupLayout bindGroupLayout);

    @Inject(method = "build", at = @At("HEAD"))
    private void phaze$giveSodiumTerrainTheGlobals(CallbackInfoReturnable<RenderPipeline> cir) {
        Identifier fragment = shaders.get(ShaderType.FRAGMENT);
        if (fragment != null && WorldColorChunkShaderPatcher.isSodiumTerrainShader(fragment.getNamespace(), fragment.getPath())) {
            withBindGroupLayout(BindGroupLayouts.GLOBALS);
            withBindGroupLayout(SodiumSectionAnimBuffer.LAYOUT);
        }
    }
}
