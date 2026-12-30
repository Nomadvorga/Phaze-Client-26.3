package vorga.phazeclient.mixins.iris;

import org.lwjgl.opengl.GL20;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.base.util.shader.IrisChunkAnimShaderPatcher;
import vorga.phazeclient.implement.chunkanimator.IrisSectionAnimBinding;

/** Locations belong to this actual linked program, rather than an ExtendedShader variant. */
@Mixin(targets = "net.irisshaders.iris.opengl.GlShaderBindings", remap = false)
public abstract class IrisExtendedShaderChunkAnimatorMixin {
    @Shadow @Final public int program;
    @Unique private boolean phaze$chunkAnimResolved;
    @Unique private int phaze$chunkAnimBuffer = -1;
    @Unique private int phaze$chunkAnimParams = -1;

    @Inject(method = "bind(Lnet/irisshaders/iris/samplers/ProgramSamplers;Lnet/irisshaders/iris/uniforms/buffer/DrawUniforms;)V",
            at = @At("TAIL"), require = 1, allow = 1, remap = false)
    private void phaze$bindSectionAnimation(CallbackInfo ci) {
        if (!phaze$chunkAnimResolved) {
            phaze$chunkAnimBuffer = GL20.glGetUniformLocation(program, IrisChunkAnimShaderPatcher.BUFFER_UNIFORM);
            phaze$chunkAnimParams = GL20.glGetUniformLocation(program, IrisChunkAnimShaderPatcher.PARAMS_UNIFORM);
            phaze$chunkAnimResolved = true;
        }
        IrisSectionAnimBinding.apply(phaze$chunkAnimBuffer, phaze$chunkAnimParams);
    }
}
