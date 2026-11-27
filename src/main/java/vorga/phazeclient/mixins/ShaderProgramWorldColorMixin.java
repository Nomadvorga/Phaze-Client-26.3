package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.CompiledShaderProgram;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.colorcorrection.WorldColorShaderHelper;

@Mixin(CompiledShaderProgram.class)
public abstract class ShaderProgramWorldColorMixin {
    @Unique
    private boolean phaze$worldColorProgramRegistered;

    @Inject(method = "apply", at = @At("TAIL"), require = 0)
    private void phaze$uploadTerrainUniformsOnBind(CallbackInfo ci) {
        int program = ((CompiledShaderProgram) (Object) this).getProgramId();
        if (!phaze$worldColorProgramRegistered) {
            WorldColorShaderHelper.registerProgramInstance(program);
            phaze$worldColorProgramRegistered = true;
        }
        WorldColorShaderHelper.uploadTerrainUniforms(program);
    }
}
