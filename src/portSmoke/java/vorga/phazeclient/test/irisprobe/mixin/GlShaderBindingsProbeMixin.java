package vorga.phazeclient.test.irisprobe.mixin;

import vorga.phazeclient.test.irisprobe.IrisProbeRecorder;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Observes actual native GL calls. Never changes a shader, status, binding or uniform. */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.opengl.GlShaderBindings", priority = 2000, remap = false)
public abstract class GlShaderBindingsProbeMixin {
    @Shadow @Final private String name;
    @Shadow @Final public int program;

    @WrapOperation(method = "<init>(Ljava/lang/String;Lnet/irisshaders/iris/pipeline/transform/PatchedShader;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;glShaderSource(ILjava/lang/String;)V"),
            require = 1, allow = 1, remap = false)
    private void probe$observeSource(int shader, String finalSource, Operation<Void> original) {
        original.call(shader, finalSource);
        // Native ctor has already assigned name and program at this exact instruction.
        IrisProbeRecorder.source(this, name, program, shader, finalSource);
    }

    @WrapOperation(method = "<init>(Ljava/lang/String;Lnet/irisshaders/iris/pipeline/transform/PatchedShader;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;glCompileShader(I)V"),
            require = 1, allow = 1, remap = false)
    private void probe$observeCompile(int shader, Operation<Void> original) {
        original.call(shader);
        IrisProbeRecorder.compiled(this, shader);
    }

    @WrapOperation(method = "<init>(Ljava/lang/String;Lnet/irisshaders/iris/pipeline/transform/PatchedShader;)V",
            at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/opengl/GlStateManager;glLinkProgram(I)V"),
            require = 1, allow = 1, remap = false)
    private void probe$observeLink(int linkedProgram, Operation<Void> original) {
        original.call(linkedProgram);
        IrisProbeRecorder.linked(this, linkedProgram);
    }

    @Inject(method = "bind(Lnet/irisshaders/iris/samplers/ProgramSamplers;Lnet/irisshaders/iris/uniforms/buffer/DrawUniforms;)V",
            at = @At("TAIL"), require = 1, allow = 1, remap = false)
    private void probe$observeBind(CallbackInfo ci) {
        // Actual order after BOTH product upload handlers is asserted from the fresh Mixin export.
        IrisProbeRecorder.bound(this, name, program);
    }
}
