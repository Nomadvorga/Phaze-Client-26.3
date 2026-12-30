package vorga.phazeclient.mixins.test;

import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;
import vorga.phazeclient.implement.hud.HudTextDrawClientProbe;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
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
        @Inject(method = "openCapture()Lvorga/phazeclient/api/system/hud/HudCapture;", at = @At("RETURN"))
        private void capture(CallbackInfoReturnable<HudCapture> cir) {
            if (cir.getReturnValue() != null) HudEditorProbe.capture(false);
        }
    }

    @Mixin(value = HudBuffer.class, remap = false)
    public abstract static class Child {
        @Inject(method = "openCapture()Lvorga/phazeclient/api/system/hud/HudCapture;", at = @At("RETURN"))
        private void capture(CallbackInfoReturnable<HudCapture> cir) {
            if (cir.getReturnValue() != null) HudEditorProbe.capture(true);
        }
    }

    @Mixin(value = PhazeGraphics.class, remap = false)
    public abstract static class Items {
        @Inject(method = "renderItem(Lnet/minecraft/world/item/ItemStack;II)V", at = @At("HEAD"))
        private void item(CallbackInfo ci) {
            if (HudEditorProbe.recording && PhazeOffscreen.capturing() != null) HudEditorProbe.cachedItems++;
        }
    }

    @Mixin(value = PaperDollRenderer.class, remap = false)
    public abstract static class Models {
        @Inject(method = "extractRenderState(Lnet/minecraft/client/renderer/entity/EntityRenderer;Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;",
                at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;extractRenderState(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/EntityRenderState;F)V"), require = 1, allow = 1)
        private static void model(CallbackInfoReturnable<?> cir) {
            if (PaperDollRenderer.isDrawing()) HudEditorProbe.model();
        }
    }

    @Mixin(value = Blur.class, remap = false)
    public abstract static class Masks {
        @Inject(method = "renderCachedPanel", at = @At("HEAD"))
        private void panel(CallbackInfoReturnable<Boolean> ci) {
            if (HudEditorProbe.recording && PhazeOffscreen.capturing() != null) HudEditorProbe.blurMasks++;
        }

        @Inject(method = {"renderCached", "renderCachedBatch"}, at = @At("HEAD"))
        private void mask(CallbackInfo ci) {
            if (HudEditorProbe.recording && PhazeOffscreen.capturing() != null) HudEditorProbe.blurMasks++;
        }
    }

    @Mixin(ChatComponent.class)
    public abstract static class Chat {
        @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V", at = @At("HEAD"))
        private void chat(CallbackInfo ci) {
            if (!HudEditorProbe.recording) return;
            HudEditorProbe.chatRenders++;
            if (PhazeOffscreen.capturing() != null) HudEditorProbe.capturedChat++;
        }
    }

    @Mixin(value = PhazeGraphics.class, remap = false)
    public abstract static class TextContext {
        @WrapOperation(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)I",
                at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;IIIZ)V"), require = 1)
        private void orderedText(GuiGraphicsExtractor extractor, Font font, FormattedCharSequence text,
                                 int x, int y, int color, boolean shadow, Operation<Void> original) {
            PhazeGraphics previous = HudTextDrawClientProbe.enterNativeTextContext((PhazeGraphics) (Object) this);
            try { original.call(extractor, font, text, x, y, color, shadow); }
            finally { HudTextDrawClientProbe.restoreNativeTextContext(previous); }
        }
    }

    @Mixin(GuiRenderState.class)
    public abstract static class TextQueue {
        @Inject(method = "addText(Lnet/minecraft/client/renderer/state/gui/GuiTextRenderState;)V",
                at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/state/gui/GuiRenderState$Node;addText(Lnet/minecraft/client/renderer/state/gui/GuiTextRenderState;)V", shift = At.Shift.AFTER), require = 1)
        private void submittedText(GuiTextRenderState text, CallbackInfo ci) {
            HudTextDrawClientProbe.observeNativeText((GuiRenderState) (Object) this, text);
        }
    }
}
