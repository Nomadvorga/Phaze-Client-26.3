package vorga.phazeclient.mixins.iris;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.irisshaders.iris.pipeline.transform.PatchShaderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import vorga.phazeclient.base.util.shader.IrisWorldColorShaderPatcher;

import java.util.LinkedHashMap;
import java.util.Map;

/** Iris 1.12 compiles every graphics/compute stage through these OpenGL bindings. */
@Mixin(targets = "net.irisshaders.iris.opengl.GlShaderBindings", remap = false)
public abstract class IrisGlShaderChunkAnimatorMixin {
    @Shadow @Final private String name;

    @ModifyExpressionValue(
            method = "<init>(Ljava/lang/String;Lnet/irisshaders/iris/pipeline/transform/PatchedShader;)V",
            at = @At(value = "INVOKE",
                    target = "Lnet/irisshaders/iris/pipeline/transform/PatchedShader;sources()Ljava/util/Map;",
                    remap = false), require = 1, allow = 1, remap = false)
    private Map<PatchShaderType, String> phaze$injectIrisShaderPatches(Map<PatchShaderType, String> sources) {
        // A geometry/tessellation stage would need to forward the terrain varying explicitly.
        String pairedVertex = sources.keySet().stream()
                .allMatch(stage -> stage == PatchShaderType.VERTEX || stage == PatchShaderType.FRAGMENT)
                ? sources.get(PatchShaderType.VERTEX) : null;
        Map<PatchShaderType, String> patched = new LinkedHashMap<>();
        sources.forEach((stage, source) -> patched.put(stage,
                IrisWorldColorShaderPatcher.patchProgram(name, source, stage == PatchShaderType.FRAGMENT, pairedVertex)));
        return patched;
    }
}
