package vorga.phazeclient.mixins.iris;

import com.llamalad7.mixinextras.sugar.Local;
import net.irisshaders.iris.gl.shader.ShaderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vorga.phazeclient.base.util.shader.IrisWorldColorShaderPatcher;

@Mixin(targets = "net.irisshaders.iris.pipeline.programs.ShaderCreator", remap = false)
public abstract class IrisShaderCreatorWorldColorMixin {
    @ModifyVariable(
            method = "createShader(Ljava/lang/String;Lnet/irisshaders/iris/gl/shader/ShaderType;Ljava/lang/String;)I",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 1,
            require = 0,
            remap = false
    )
    private static String phaze$patchWorldProgramSource(String source,
            @Local(argsOnly = true, ordinal = 0) String name, @Local(argsOnly = true) ShaderType type) {
        return IrisWorldColorShaderPatcher.patchProgram(name, source, type == ShaderType.FRAGMENT);
    }
}
