package vorga.phazeclient.mixins.iris;

import net.irisshaders.iris.gl.shader.ShaderType;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import vorga.phazeclient.base.util.shader.IrisWorldColorShaderPatcher;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.gl.shader.GlShader", remap = false)
public abstract class IrisGlShaderSourcePatchMixin {

    @ModifyArgs(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/irisshaders/iris/gl/shader/GlShader;createShader(Lnet/irisshaders/iris/gl/shader/ShaderType;Ljava/lang/String;Ljava/lang/String;)I",
                    remap = false
            ),
            remap = false
    )
    private static void phaze$injectIrisShaderPatches(Args args) {
        String name = args.get(1);
        String source = args.get(2);

        args.set(2, IrisWorldColorShaderPatcher.patchProgram(name, source, args.get(0) == ShaderType.FRAGMENT));
    }
}
