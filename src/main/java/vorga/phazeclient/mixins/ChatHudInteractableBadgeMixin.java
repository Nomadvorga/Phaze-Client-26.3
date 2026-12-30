package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.api.system.hud.ChatAnimationFrameAccess;
import vorga.phazeclient.api.system.hud.ChatHudBadgeRenderAccess;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.base.util.PhazeBadgeUtil;
import vorga.phazeclient.implement.features.modules.chat.ChatHelper;

@Mixin(targets = "net.minecraft.client.gui.components.ChatComponent$DrawingFocusedGraphicsAccess")
abstract class ChatHudInteractableBadgeMixin implements ChatHudBadgeRenderAccess {
    @Shadow @Final private GuiGraphicsExtractor graphics;

    @ModifyVariable(method = "handleMessage", at = @At("HEAD"), argsOnly = true, require = 1)
    private FormattedCharSequence phaze$styleLine(FormattedCharSequence text) {
        return ChatHelper.getInstance().styleLine(text);
    }

    @ModifyVariable(method = "fill(IIIII)V", at = @At("HEAD"), argsOnly = true, ordinal = 4, require = 1)
    private int phaze$backgroundOpacity(int color) {
        ChatHelper chat = ChatHelper.getInstance();
        return chat.isEnabled() ? Math.round((color >>> 24) * chat.chatOpacity.getValue()) << 24 | color & 0xFFFFFF : color;
    }

    @Override public void phaze$recordElement(float x1, float y1, float x2, float y2, net.minecraft.client.multiplayer.chat.GuiMessage.Line line) {
        var client = Minecraft.getInstance();
        boolean latest = client.gui.hud.getChat() instanceof ChatAnimationFrameAccess access && access.phaze$isLatestChatLine(line);
        ExordiumAnimationBridge.recordChatElement(PhazeGraphics.of(graphics), x1, y1, x2, y2, latest);
    }

    @Override public void phaze$drawBadge(int y, float opacity, boolean codeBadge) {
        int alpha = Math.clamp(Math.round(opacity * 255), 0, 255);
        PhazeBadgeUtil.drawChatBadgeAsText(PhazeGraphics.of(graphics), Minecraft.getInstance().font, -1, y - 1, alpha << 24 | 0xFFFFFF, codeBadge);
    }
}
