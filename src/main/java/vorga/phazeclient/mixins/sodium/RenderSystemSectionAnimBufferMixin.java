package vorga.phazeclient.mixins.sodium;

import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.chunkanimator.SodiumSectionAnimBuffer;

/**
 * Bind alongside Sodium's section times, after the terrain pipeline has been selected. This also covers
 * passes that don't call vanilla's bindDefaultUniforms and leaves unrelated render passes alone.
 */
@Mixin(value = DefaultChunkRenderer.class, remap = false)
public abstract class RenderSystemSectionAnimBufferMixin {
    @Inject(method = "render", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lcom/mojang/renderpearl/api/commands/RenderPass;setUniform(Ljava/lang/String;Lcom/mojang/renderpearl/api/buffers/GpuBuffer;)V"),
            require = 1, allow = 1, remap = false)
    private void phaze$bindSectionAnimation(CallbackInfo ci, @Local(argsOnly = true) RenderPass renderPass) {
        renderPass.setUniform("Globals", RenderSystem.getGlobalSettingsUniform());
        renderPass.setUniform(SodiumSectionAnimBuffer.UNIFORM, SodiumSectionAnimBuffer.buffer());
    }
}
