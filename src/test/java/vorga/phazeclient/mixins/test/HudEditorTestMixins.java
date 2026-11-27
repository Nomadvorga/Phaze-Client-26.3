package vorga.phazeclient.mixins.test;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.api.system.hud.HudBuffer;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.api.system.shape.implement.Blur;
import vorga.phazeclient.implement.features.modules.hud.HudEditorProbe;
import vorga.phazeclient.implement.hud.PaperDollRenderer;

public final class HudEditorTestMixins {
    private HudEditorTestMixins() {}

    @Mixin(value = BatchedHudBuffer.class, remap = false)
    public abstract static class Batch {
        @Inject(method = "openCapture", at = @At("RETURN"))
        private void capture(CallbackInfoReturnable<HudCapture> cir) {
            if (cir.getReturnValue() != null) HudEditorProbe.capture(false);
        }
    }

    @Mixin(value = HudBuffer.class, remap = false)
    public abstract static class Child {
        @Inject(method = "openCapture", at = @At("RETURN"))
        private void capture(CallbackInfoReturnable<HudCapture> cir) {
            if (cir.getReturnValue() != null) HudEditorProbe.capture(true);
        }
    }

    @Mixin(GuiGraphics.class)
    public abstract static class Items {
        @Inject(method = "renderItem(Lnet/minecraft/world/item/ItemStack;II)V", at = @At("HEAD"))
        private void item(CallbackInfo ci) {
            if (HudEditorProbe.recording && HudBuffer.activeCaptureTarget >= 0) HudEditorProbe.cachedItems++;
        }
    }

    @Mixin(EntityRenderDispatcher.class)
    public abstract static class Models {
        @Inject(method = "render(Lnet/minecraft/world/entity/Entity;DDDFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
                at = @At("HEAD"))
        private void model(CallbackInfo ci) {
            if (PaperDollRenderer.isDrawing()) HudEditorProbe.model();
        }
    }

    @Mixin(value = Blur.class, remap = false)
    public abstract static class Masks {
        @Inject(method = {"renderCached", "renderCachedBatch"}, at = @At("HEAD"))
        private void mask(CallbackInfo ci) {
            if (HudEditorProbe.recording && HudBuffer.activeCaptureTarget >= 0) HudEditorProbe.blurMasks++;
        }
    }

    @Mixin(ChatComponent.class)
    public abstract static class Chat {
        @Inject(method = "render", at = @At("HEAD"))
        private void chat(CallbackInfo ci) {
            if (!HudEditorProbe.recording) return;
            HudEditorProbe.chatRenders++;
            if (HudBuffer.activeCaptureTarget >= 0) HudEditorProbe.capturedChat++;
        }
    }
}
