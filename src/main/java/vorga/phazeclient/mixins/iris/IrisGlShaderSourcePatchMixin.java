package vorga.phazeclient.mixins.iris;

import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;
import vorga.phazeclient.base.util.shader.IrisWorldColorShaderPatcher;
import vorga.phazeclient.base.util.shader.IrisEntityShaderPatcher;
import vorga.phazeclient.base.util.shader.IrisFluidShaderPatcher;
import vorga.phazeclient.base.util.shader.IrisSkyShaderPatcher;

/**
 * Source patches for the programs Iris still compiles through {@code GlShader} (composite and final passes):
 * world colour correction, sky, entity and fluid tints. World programs are patched in
 * {@link IrisShaderCreatorWorldColorMixin}.
 */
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

        // Source sniffing inside catches non-chunk shaders and
        // unusual pipelines, returning them unchanged.
        String patched = IrisWorldColorShaderPatcher.patch(source);

        // Separate sky-pass patcher for the majority of Iris shader
        // packs that rebuild the sky procedurally and therefore
        // ignore vanilla's already-tinted sky dome.
        patched = IrisSkyShaderPatcher.patch(name, patched);
        patched = IrisEntityShaderPatcher.patch(name, patched);
        patched = IrisFluidShaderPatcher.patch(name, patched);

        args.set(2, patched);
    }
}
