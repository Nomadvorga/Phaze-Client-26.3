package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.ARGB;
import net.minecraft.util.FormattedCharSequence;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.base.util.PhazeBadgeUtil;

/** Draws the Phaze badge into its slot at the start of a chat line, under the line's text. */
@Mixin(targets = {
        "net.minecraft.client.gui.components.ChatComponent$DrawingBackgroundGraphicsAccess",
        "net.minecraft.client.gui.components.ChatComponent$DrawingFocusedGraphicsAccess"
})
public abstract class ChatLineBadgeMixin {
    // remap = false: Mixin rejects a remappable shadow field on a mixin with several targets.
    @Shadow(remap = false) @Final private GuiGraphicsExtractor graphics;

    @Inject(method = "handleMessage", at = @At("HEAD"))
    private void phaze$drawBadge(int textTop, float opacity, FormattedCharSequence message, CallbackInfoReturnable<Boolean> cir) {
        int badge = PhazeBadgeUtil.badgeAt(message);
        if (badge == PhazeBadgeUtil.NO_BADGE) {
            return;
        }
        PhazeBadgeUtil.drawChatBadgeAsText(
                PhazeGraphics.of(graphics), Minecraft.getInstance().font, -1.0F, textTop - 1.0F,
                ARGB.white(opacity), badge == PhazeBadgeUtil.CODE_BADGE
        );
    }
}
