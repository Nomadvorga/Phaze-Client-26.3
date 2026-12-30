package vorga.phazeclient.mixins.iris;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.colorcorrection.WorldColorShaderHelper;

/** Upload after Iris has selected the program and bound its own resources. */
@Mixin(targets = "net.irisshaders.iris.opengl.GlShaderBindings", remap = false)
public abstract class IrisProgramWorldColorMixin {
    @Shadow @Final public int program;
    @Unique private boolean phaze$worldColorProgramRegistered;

    @Inject(method = "bind(Lnet/irisshaders/iris/samplers/ProgramSamplers;Lnet/irisshaders/iris/uniforms/buffer/DrawUniforms;)V",
            at = @At("TAIL"), require = 1, allow = 1, remap = false)
    private void phaze$uploadWorldColorUniforms(CallbackInfo ci) {
        if (!phaze$worldColorProgramRegistered) {
            WorldColorShaderHelper.registerProgramInstance(program);
            phaze$worldColorProgramRegistered = true;
        }
        WorldColorShaderHelper.uploadTerrainUniforms(program);
    }
}
