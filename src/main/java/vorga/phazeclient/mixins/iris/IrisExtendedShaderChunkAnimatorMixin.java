package vorga.phazeclient.mixins.iris;

import com.mojang.renderpearl.backend.opengl.GlProgram;
import org.lwjgl.opengl.GL20;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.base.util.shader.IrisChunkAnimShaderPatcher;
import vorga.phazeclient.api.system.colorcorrection.WorldColorShaderHelper;
import vorga.phazeclient.implement.chunkanimator.IrisSectionAnimBinding;

/**
 * Shader pack path of the World Animator: when Iris binds one of its world programs, a terrain program
 * patched by {@link IrisChunkAnimShaderPatcher} gets the section buffer and the animation parameters.
 */
@Mixin(targets = "net.irisshaders.iris.pipeline.programs.ExtendedShader", remap = false)
public abstract class IrisExtendedShaderChunkAnimatorMixin {
    @Unique
    private boolean phaze$chunkAnimResolved;
    @Unique
    private int phaze$chunkAnimBuffer = -1;
    @Unique
    private int phaze$chunkAnimParams = -1;

    @Inject(method = "iris$setupState(Ljava/util/List;)V", at = @At("TAIL"), remap = false, require = 0)
    private void phaze$bindSectionAnimation(CallbackInfo ci) {
        int program = ((GlProgram) (Object) this).getProgramId();
        if (!phaze$chunkAnimResolved) {
            WorldColorShaderHelper.registerProgramInstance(program);
            phaze$chunkAnimBuffer = GL20.glGetUniformLocation(program, IrisChunkAnimShaderPatcher.BUFFER_UNIFORM);
            phaze$chunkAnimParams = GL20.glGetUniformLocation(program, IrisChunkAnimShaderPatcher.PARAMS_UNIFORM);
            phaze$chunkAnimResolved = true;
        }
        WorldColorShaderHelper.uploadTerrainUniforms(program);
        IrisSectionAnimBinding.apply(phaze$chunkAnimBuffer, phaze$chunkAnimParams);
    }
}
