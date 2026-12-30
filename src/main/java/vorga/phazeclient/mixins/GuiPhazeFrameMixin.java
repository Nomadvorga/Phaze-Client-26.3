package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import vorga.phazeclient.api.system.logging.FullLog;
import vorga.phazeclient.api.system.logging.FullLogGui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.gfx.PhazeGui;
import vorga.phazeclient.implement.features.modules.feedback.LowHealthWarning;

@Mixin(Gui.class)
public abstract class GuiPhazeFrameMixin {
    @Inject(method = "setScreen", at = @At("HEAD"), require = 1)
    private void phaze$fullLogScreen(Screen next, CallbackInfo ci) {
        if (!FullLog.isEnabled()) return;
        Screen current = ((Gui) (Object) this).screen();
        if (FullLogGui.isPhazeTarget(current)) FullLog.event("PHAZE_GUI", "CLOSE screen=" + current.getClass().getSimpleName());
        if (FullLogGui.isPhazeTarget(next)) FullLog.event("PHAZE_GUI", "OPEN screen=" + next.getClass().getSimpleName());
    }

    @Shadow
    @Final
    private GuiRenderState guiRenderState;

    @Inject(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState;reset()V", shift = At.Shift.AFTER), require = 1)
    private void phaze$beginExtract(CallbackInfo ci) {
        vorga.phazeclient.implement.cosmetics.CosmeticsGpuRenderer.endFrame();
        PhazeGui.beginExtract(this.guiRenderState);
    }

    @WrapOperation(method = "extractRenderState", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;applyCursor(Lcom/mojang/blaze3d/platform/Window;)V"), require = 1)
    private void phaze$renderLowHealthAboveGui(GuiGraphicsExtractor graphics, Window window, Operation<Void> original) {
        LowHealthWarning warning = LowHealthWarning.getInstance();
        if (warning.isEnabled()) {
            graphics.nextStratum();
            warning.render(PhazeGraphics.of(graphics));
        }
        original.call(graphics, window);
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"), require = 1)
    private void phaze$endExtract(CallbackInfo ci) {
        PhazeGui.endExtract(this.guiRenderState);
        CursorManager.reapply();
    }
}
