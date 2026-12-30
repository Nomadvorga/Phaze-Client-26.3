package vorga.phazeclient.mixins;

import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.util.FormattedCharSequence;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.hud.ChatHudBadgeRenderAccess;
import vorga.phazeclient.api.system.hud.ChatMessageAnimationRenderState;
import vorga.phazeclient.base.util.PhazeBadgeUtil;

@Mixin(targets = "net.minecraft.client.gui.components.ChatComponent$1")
abstract class ChatHudLineConsumerMixin {
    @Inject(method = "accept(Lnet/minecraft/client/multiplayer/chat/GuiMessage$Line;IF)V", at = @At("HEAD"))
    private void phaze$beginMessageAnimation(GuiMessage.Line line, int index, float opacity, CallbackInfo ci) {
        ChatMessageAnimationRenderState.begin(line);
    }

    @Inject(method = "accept(Lnet/minecraft/client/multiplayer/chat/GuiMessage$Line;IF)V", at = @At("RETURN"))
    private void phaze$endMessageAnimation(GuiMessage.Line line, int index, float opacity, CallbackInfo ci) {
        ChatMessageAnimationRenderState.end();
    }

    @WrapOperation(
            method = "accept(Lnet/minecraft/client/multiplayer/chat/GuiMessage$Line;IF)V",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;handleMessage(IFLnet/minecraft/util/FormattedCharSequence;)Z"
            ), require = 1
    )
    private boolean phaze$offsetAllGlyphs(@Coerce Object backend, int y, float opacity, FormattedCharSequence text,
                                          Operation<Boolean> original) {
            if (vorga.phazeclient.api.system.hud.ExordiumAnimationBridge.isCapturingChat()
                    && backend instanceof ChatHudBadgeRenderAccess capture) {
                var renderer = net.minecraft.client.Minecraft.getInstance().font;
                capture.phaze$recordElement(-1, y - 1, renderer.width(text) + 2, y + 10,
                        ChatMessageAnimationRenderState.line());
            }
            phaze$drawBadgeIfNeeded(backend, y, opacity, text);
            return original.call(backend, y, opacity, text);
    }

    private static void phaze$drawBadgeIfNeeded(Object backend, int y, float opacity, FormattedCharSequence text) {
        if (!(backend instanceof ChatHudBadgeRenderAccess badgeRenderer)) return;
        int badge = PhazeBadgeUtil.badgeAt(text);
        if (badge != PhazeBadgeUtil.NO_BADGE) {
            badgeRenderer.phaze$drawBadge(y, opacity, badge == PhazeBadgeUtil.CODE_BADGE);
        }
    }

    private static void phaze$translateActive(org.joml.Matrix3x2f pose) {
        pose.translate(ChatMessageAnimationRenderState.dx(), ChatMessageAnimationRenderState.dy());
    }

    private static void phaze$restoreActive(org.joml.Matrix3x2f pose) {
        pose.translate(-ChatMessageAnimationRenderState.dx(), -ChatMessageAnimationRenderState.dy());
    }
}
