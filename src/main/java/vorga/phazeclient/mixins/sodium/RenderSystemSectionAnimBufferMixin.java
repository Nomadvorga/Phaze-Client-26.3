package vorga.phazeclient.mixins.sodium;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.chunkanimator.SodiumSectionAnimBuffer;

/**
 * Sodium's terrain pipelines declare {@link SodiumSectionAnimBuffer#UNIFORM}, and a declared uniform must be
 * bound in every pass that draws with them. Binding it with vanilla's default uniforms covers all level
 * passes without depending on Sodium's draw code. Only loaded with Sodium.
 */
@Mixin(RenderSystem.class)
public abstract class RenderSystemSectionAnimBufferMixin {
    @Inject(method = "bindDefaultUniforms", at = @At("TAIL"))
    private static void phaze$bindSectionAnimation(RenderPass renderPass, CallbackInfo ci) {
        renderPass.setUniform(SodiumSectionAnimBuffer.UNIFORM, SodiumSectionAnimBuffer.buffer());
    }
}
