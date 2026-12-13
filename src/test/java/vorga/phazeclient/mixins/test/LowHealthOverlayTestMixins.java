package vorga.phazeclient.mixins.test;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.LowHealthOverlayProbe;
import vorga.phazeclient.implement.features.modules.other.LowHealthWarning;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.NativeImage;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

/** Test-mod-only observers. No cancellation, redirects, or replacement rendering. */
public final class LowHealthOverlayTestMixins {
    private LowHealthOverlayTestMixins() {}

    @Mixin(Gui.class)
    public abstract static class Frames {
        @Inject(method = "extractRenderState", at = @At("HEAD"))
        private void begin(CallbackInfo ci) { LowHealthOverlayProbe.beginFrame(); }

        @Inject(method = "extractRenderState", at = @At("RETURN"))
        private void end(CallbackInfo ci) { LowHealthOverlayProbe.endFrame(); }
    }

    @Mixin(GuiGraphicsExtractor.class)
    public abstract static class Draws {
        @Inject(method = "nextStratum()V", at = @At("TAIL"))
        private void flushed(CallbackInfo ci) {
            LowHealthOverlayProbe.flushed(PhazeGraphics.of((GuiGraphicsExtractor) (Object) this));
        }
    }

    @Mixin(value = PhazeGraphics.class, remap = false)
    public abstract static class Masks {
        @Inject(method = "blit(Lvorga/phazeclient/api/system/gfx/PhazeGraphics$Layer;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V", at = @At("HEAD"))
        private void mask(PhazeGraphics.Layer layer, Identifier texture, int x, int y,
                          float u, float v, int width, int height, int regionWidth, int regionHeight,
                          int textureWidth, int textureHeight, int color, CallbackInfo ci) {
            LowHealthOverlayProbe.mask((PhazeGraphics) (Object) this, layer, texture, x, y, width, height, color);
        }
    }

    @Mixin(value = LowHealthWarning.class, remap = false)
    public abstract static class Warning {
        // The mask is queued directly into the GUI state. Observe its actual submission.
        @org.spongepowered.asm.mixin.Unique private static boolean phazeTest$submitted;

        @Inject(method = "drawVignette", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                target = "Lvorga/phazeclient/api/system/gfx/PhazeGraphics;blit(Lvorga/phazeclient/api/system/gfx/PhazeGraphics$Layer;Lnet/minecraft/resources/Identifier;IIFFIIIIIII)V"))
        private static void submitted(CallbackInfo ci) { phazeTest$submitted = true; }

        @Inject(method = "render", at = @At("HEAD"))
        private void begin(PhazeGraphics context, CallbackInfoReturnable<Boolean> cir) {
            phazeTest$submitted = false;
            LowHealthOverlayProbe.beginWarning(context);
        }

        @Inject(method = "render", at = @At("RETURN"))
        private void end(PhazeGraphics context, CallbackInfoReturnable<Boolean> cir) {
            LowHealthOverlayProbe.endWarning(cir.getReturnValue());
            if (phazeTest$submitted) LowHealthOverlayProbe.flushed(context);
        }
    }

    @Mixin(net.minecraft.client.gui.Hud.class)
    public abstract static class Hud {
        @Inject(method = "extractRenderState", at = @At("TAIL"))
        private void hud(CallbackInfo ci) { LowHealthOverlayProbe.hud(); }

        // Observe the populated-objective overload, not the empty sidebar dispatcher.
        @Inject(method = "displayScoreboardSidebar(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/world/scores/Objective;)V", at = @At("TAIL"))
        private void scoreboard(CallbackInfo ci) { LowHealthOverlayProbe.scoreboard(); }
    }

    @Mixin(DebugScreenOverlay.class)
    public abstract static class Debug {
        @Inject(method = "extractRenderState", at = @At("TAIL"))
        private void debug(CallbackInfo ci) { LowHealthOverlayProbe.debug(); }
    }

    @Mixin(Screen.class)
    public abstract static class Screens {
        @Inject(method = "extractRenderStateWithTooltipAndSubtitles", at = @At("TAIL"))
        private void screen(CallbackInfo ci) { LowHealthOverlayProbe.screen((Screen) (Object) this); }
    }

    @Mixin(NativeImage.class)
    public abstract static class Images {
        @Inject(method = "<init>(Lcom/mojang/blaze3d/platform/NativeImage$Format;IIZ)V", at = @At("RETURN"))
        private void allocation(CallbackInfo ci) { LowHealthOverlayProbe.allocatedImage(); }
    }

    @Mixin(net.minecraft.client.renderer.texture.DynamicTexture.class)
    public abstract static class Uploads {
        @Inject(method = "upload", at = @At("HEAD"))
        private void upload(CallbackInfo ci) { LowHealthOverlayProbe.uploadedImage(); }
    }

    @Mixin(RenderTarget.class)
    public abstract static class Framebuffers {
        @Inject(method = "<init>", at = @At("RETURN"))
        private void allocation(CallbackInfo ci) { LowHealthOverlayProbe.framebuffer(); }

        @Inject(method = "createBuffers", at = @At("HEAD"))
        private void use(CallbackInfo ci) { LowHealthOverlayProbe.framebuffer(); }
    }

    @Mixin(TextureManager.class)
    public abstract static class Textures {
        @Inject(method = "register(Lnet/minecraft/resources/Identifier;Lnet/minecraft/client/renderer/texture/AbstractTexture;)V", at = @At("HEAD"))
        private void register(Identifier id, net.minecraft.client.renderer.texture.AbstractTexture texture, CallbackInfo ci) {
            LowHealthOverlayProbe.registered(id);
        }
    }
}
