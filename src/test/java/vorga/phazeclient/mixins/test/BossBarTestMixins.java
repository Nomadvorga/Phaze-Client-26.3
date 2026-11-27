package vorga.phazeclient.mixins.test;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.implement.features.modules.hud.BossBarProbe;

import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.gui.components.LerpingBossEvent;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.world.BossEvent;

public final class BossBarTestMixins {
    private BossBarTestMixins() {}

    @Mixin(BossHealthOverlay.class)
    public interface Bars {
        @Accessor("events") Map<UUID, LerpingBossEvent> phazeTest$getBars();
    }

    @Mixin(MouseHandler.class)
    public interface MouseState {
        @Accessor("activeButton") int phazeTest$getActiveButton();
    }

    @Mixin(value = BossHealthOverlay.class, priority = 900)
    public abstract static class ForeignHooks {
        @Shadow @Final private static Identifier[] BAR_PROGRESS_SPRITES;

        @Inject(method = "render", at = @At("HEAD"), cancellable = true)
        private void foreignRender(GuiGraphics context, CallbackInfo ci) {
            BossBarProbe.foreignRender();
            if (BossBarProbe.cancelRender) ci.cancel();
        }

        @Inject(method = "drawBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;I[Lnet/minecraft/resources/Identifier;[Lnet/minecraft/resources/Identifier;)V",
                at = @At("HEAD"), cancellable = true)
        private void foreignProgress(GuiGraphics context, int x, int y, BossEvent bar, int width,
                                     Identifier[] textures, Identifier[] notches, CallbackInfo ci) {
            boolean progress = textures == BAR_PROGRESS_SPRITES;
            BossBarProbe.foreignPass(progress);
            if (progress && BossBarProbe.cancelProgress) ci.cancel();
        }

        @ModifyArg(method = "drawBar(Lnet/minecraft/client/gui/GuiGraphics;IILnet/minecraft/world/BossEvent;I[Lnet/minecraft/resources/Identifier;[Lnet/minecraft/resources/Identifier;)V",
                at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Ljava/util/function/Function;Lnet/minecraft/resources/Identifier;IIIIIIII)V", ordinal = 0), index = 1)
        private Identifier foreignTexture(Identifier texture) {
            return BossBarProbe.replaceProgress && texture.getPath().endsWith("_progress")
                    ? BossBarProbe.FOREIGN_TEXTURE : texture;
        }
    }

    @Mixin(BossHealthOverlay.class)
    public abstract static class Renders {
        @WrapMethod(method = "render")
        private void observeRender(GuiGraphics context, Operation<Void> original) {
            long started = BossBarProbe.enterRender();
            try {
                original.call(context);
            } finally {
                BossBarProbe.exitRender(started);
            }
        }
    }

    @Mixin(GuiGraphics.class)
    public abstract static class Draws {
        @WrapMethod(method = "blitSprite(Ljava/util/function/Function;Lnet/minecraft/resources/Identifier;IIIIIIII)V")
        private void observeSprite(Function<Identifier, RenderType> layer, Identifier texture,
                                   int textureWidth, int textureHeight, int u, int v,
                                   int x, int y, int width, int height, Operation<Void> original) {
            Identifier previous = BossBarProbe.sprite;
            if (BossBarProbe.recording) BossBarProbe.sprite = texture;
            try {
                original.call(layer, texture, textureWidth, textureHeight, u, v, x, y, width, height);
            } finally {
                BossBarProbe.sprite = previous;
            }
        }

        @Inject(method = "innerBlit(Ljava/util/function/Function;Lnet/minecraft/resources/Identifier;IIIIFFFFI)V", at = @At("RETURN"))
        private void observeQuad(Function<Identifier, RenderType> layer, Identifier atlas,
                                 int x1, int x2, int y1, int y2, float u1, float u2, float v1, float v2,
                                 int color, CallbackInfo ci) {
            BossBarProbe.quad((GuiGraphics) (Object) this, x1, x2, y1, y2, color);
        }

        @Inject(method = "drawString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)I", at = @At("HEAD"))
        private void observeName(Font renderer, Component name, int x, int y, int color, CallbackInfoReturnable<Integer> cir) {
            BossBarProbe.text(name);
        }
    }

    @Mixin(Font.class)
    public abstract static class Widths {
        @Inject(method = "width(Lnet/minecraft/network/chat/FormattedText;)I", at = @At("HEAD"))
        private void observeWidth(FormattedText text, CallbackInfoReturnable<Integer> cir) { BossBarProbe.width(text); }
    }

    @Mixin(value = ExordiumAnimationBridge.class, remap = false)
    public abstract static class Buffers {
        @Inject(method = "afterBufferRender", at = @At("RETURN"))
        private static void observeCapture(Object instance, CallbackInfo ci) { BossBarProbe.buffer(instance); }

        @Inject(method = "deferBufferedComponent", at = @At("RETURN"))
        private static void observeCache(Object buffer, CallbackInfoReturnable<Boolean> cir) {
            BossBarProbe.cached(buffer, cir.getReturnValueZ());
        }
    }

    @Mixin(NativeImage.class)
    public abstract static class Images {
        @Inject(method = "<init>(Lcom/mojang/blaze3d/platform/NativeImage$Format;IIZ)V", at = @At("RETURN"))
        private void image(CallbackInfo ci) { if (BossBarProbe.insideRender()) BossBarProbe.images++; }

        @Inject(method = "_upload(IIIIIIIZ)V", at = @At("HEAD"))
        private void upload(CallbackInfo ci) { if (BossBarProbe.insideRender()) BossBarProbe.uploads++; }
    }

    @Mixin(TextureManager.class)
    public abstract static class Textures {
        @Inject(method = "registerTexture", at = @At("HEAD"))
        private void register(CallbackInfo ci) { if (BossBarProbe.insideRender()) BossBarProbe.registrations++; }
    }
}
