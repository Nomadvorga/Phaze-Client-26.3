package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import vorga.phazeclient.base.util.PhazeBadgeUtil;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.implement.features.modules.hud.TabEditor;
import vorga.phazeclient.implement.features.modules.other.Animations;
import vorga.phazeclient.implement.features.modules.other.NickHider;

import java.util.Collection;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;

@Mixin(PlayerTabOverlay.class)
public class PlayerListHudMixin {
    @Unique
    private boolean phaze$tabTransformPushed = false;
    @Unique
    private List<PlayerInfo> phaze$rowEntries;
    @Unique
    private int phaze$rowIndex;

    @Inject(method = "getPlayerInfos", at = @At("RETURN"), cancellable = true)
    private void phaze$moveSelfToTop(CallbackInfoReturnable<List<PlayerInfo>> cir) {
        Minecraft client = Minecraft.getInstance();
        Collection<PlayerInfo> listed = client.player == null ? null
                : client.player.connection.getListedOnlinePlayers();
        List<PlayerInfo> shown = TabEditor.getInstance().moveSelfFirst(cir.getReturnValue(), listed);
        phaze$rowEntries = shown;
        if (shown != cir.getReturnValue()) {
            cir.setReturnValue(shown);
        }
    }

    @ModifyExpressionValue(
            method = "extractRenderState",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;header:Lnet/minecraft/network/chat/Component;", opcode = Opcodes.GETFIELD)
    )
    private Component phaze$disableHeader(Component header) {
        return TabEditor.getInstance().hidesHeader() ? null : header;
    }

    @ModifyExpressionValue(
            method = "extractRenderState",
            at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;footer:Lnet/minecraft/network/chat/Component;", opcode = Opcodes.GETFIELD)
    )
    private Component phaze$disableFooter(Component footer) {
        return TabEditor.getInstance().hidesFooter() ? null : footer;
    }

    @ModifyExpressionValue(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientPacketListener;onlineMode()Z")
    )
    private boolean phaze$playerHeads(boolean original) {
        return original && TabEditor.getInstance().showsPlayerHeads();
    }

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "CONSTANT", args = "intValue=13"))
    private int phaze$pingSlotWidth(int original) {
        Minecraft client = Minecraft.getInstance();
        return TabEditor.getInstance().pingSlotWidth(original, client.font);
    }

    // Vanilla fills the header, the list and the footer with this constant, in that order.
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "CONSTANT", args = "intValue=-2147483648", ordinal = 0))
    private int phaze$headerColor(int original) {
        return TabEditor.getInstance().headerColor(original);
    }

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "CONSTANT", args = "intValue=-2147483648", ordinal = 1))
    private int phaze$backgroundColor(int original) {
        return TabEditor.getInstance().backgroundColor(original);
    }

    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "CONSTANT", args = "intValue=-2147483648", ordinal = 2))
    private int phaze$footerColor(int original) {
        return TabEditor.getInstance().footerColor(original);
    }

    /** The third fill is the per-row strip; rows are drawn in list order, one fill each. */
    @WrapOperation(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V", ordinal = 2)
    )
    private void phaze$rowColor(GuiGraphicsExtractor context, int x1, int y1, int x2, int y2, int color, Operation<Void> operation) {
        int row = phaze$rowIndex++;
        List<PlayerInfo> entries = phaze$rowEntries;
        PlayerInfo entry = entries != null && row < entries.size() ? entries.get(row) : null;
        operation.call(context, x1, y1, x2, y2, TabEditor.getInstance().rowColor(color, entry));
    }

    @Inject(method = "extractPingIcon", at = @At("HEAD"), cancellable = true)
    private void phaze$renderPingAsNumber(GuiGraphicsExtractor context, int width, int x, int y, PlayerInfo entry, CallbackInfo ci) {
        TabEditor editor = TabEditor.getInstance();
        if (!editor.isEnabled()) {
            return;
        }
        ci.cancel();
        int ping = entry.getLatency();
        if (editor.hidesPing(ping)) {
            return;
        }

        Font renderer = Minecraft.getInstance().font;
        String text = String.valueOf(ping);
        int textWidth = renderer.width(text);
        int textX = x + width - textWidth - 1;
        PhazeGraphics graphics = PhazeGraphics.of(context);
        ExordiumAnimationBridge.recordTabElement(
                graphics, textX - 1.0F, y - 1.0F, textX + textWidth + 1.0F, y + 10.0F
        );
        graphics.drawString(renderer, text, textX, y, phaze$applyTabAlpha(editor.pingTextColor(ping)),
                editor.pingNumberShadow.isValue());
    }

    /**
     * Push a translation matrix at the start of the tab list render so the
     * whole list slides up/down. The offset itself is computed once per
     * frame inside {@link InGameHudTabSlideMixin} so the open and close
     * branches share the same interpolated value.
     *
     * We also flush prior batches before pushing and again at the matching
     * pop so DrawContext doesn't merge our translated text/icons with HUDs
     * rendered immediately before/after the tab list - that's the source
     * of the "text seems to lag behind the background" effect, since text
     * runs through a deferred font batch that previously inherited a stale
     * matrix.
     */
    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void phaze$resetTabAnimationState(GuiGraphicsExtractor context, int scaledWindowWidth,
                                              net.minecraft.world.scores.Scoreboard scoreboard,
                                              net.minecraft.world.scores.Objective objective,
                                              CallbackInfo ci) {
        phaze$tabTransformPushed = false;
        phaze$rowIndex = 0;
    }

    // Anchored on the header read, not the header fill: that fill is skipped
    // when the server sends no header or Tab Editor hides it.
    @Inject(
            method = "extractRenderState",
            at = @At(
                    value = "FIELD",
                    target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;header:Lnet/minecraft/network/chat/Component;",
                    opcode = Opcodes.GETFIELD,
                    ordinal = 0
            ),
            locals = LocalCapture.CAPTURE_FAILHARD
    )
    private void phaze$pushTabSlide(GuiGraphicsExtractor context, int scaledWindowWidth,
                                    net.minecraft.world.scores.Scoreboard scoreboard,
                                    net.minecraft.world.scores.Objective objective,
                                    CallbackInfo ci,
                                    List<PlayerInfo> entries,
                                    List<?> scoreEntries,
                                    int emptyWidth,
                                    int maxNameWidth,
                                    int maxScoreWidth,
                                    int totalPlayers,
                                    int rowsPerColumn,
                                    int columns,
                                    boolean showSkins,
                                    int scoreWidth,
                                    int columnWidth,
                                    int left,
                                    int top,
                                    int totalWidth,
                                    List<?> headerLines) {
        Animations module = Animations.getInstance();
        if (module == null || !module.isTabSlideEnabled() || phaze$tabTransformPushed) {
            return;
        }

        if (ExordiumAnimationBridge.isCapturingPlayerList()) {
            float pivotX = scaledWindowWidth * 0.5F;
            float pivotY = module.isTabSlideScaleStyle()
                    ? top
                    : top + rowsPerColumn * 9.0F * 0.5F;
            ExordiumAnimationBridge.recordTabGeometry(pivotX, pivotY);
            return;
        }

        context.pose().pushMatrix();
        phaze$tabTransformPushed = true;

        if (module.isTabSlideStyle()) {
            float offsetY = module.currentTabSlideOffset();
            if (offsetY != 0.0F) {
                context.pose().translate(0.0F, offsetY);
            }
            return;
        }

        float progress = module.currentTabProgress();
        float scale = Math.max(0.01F, progress);
        // Vanilla always centers the final TAB rectangle (including a wider
        // server header/footer) on the screen. "left" only belongs to the
        // player grid calculated before that widening, so combining it with
        // totalWidth shifts the animation pivot to the right on such servers.
        float pivotX = scaledWindowWidth * 0.5F;
        float pivotY = module.isTabSlideScaleStyle()
                ? top
                : top + rowsPerColumn * 9.0F * 0.5F;
        context.pose().translate(pivotX, pivotY);
        context.pose().scale(scale, scale);
        context.pose().translate(-pivotX, -pivotY);
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void phaze$popTabSlide(GuiGraphicsExtractor context, int scaledWindowWidth,
                                   net.minecraft.world.scores.Scoreboard scoreboard,
                                   net.minecraft.world.scores.Objective objective,
                                   CallbackInfo ci) {
        Animations module = Animations.getInstance();
        if (module == null || !module.isTabSlideEnabled() || !phaze$tabTransformPushed) {
            return;
        }
        context.pose().popMatrix();
        phaze$tabTransformPushed = false;
    }

    /**
     * Every tab-name edit in one chain: a cancellable RETURN inject that sets a value returns
     * on the spot and skips the injects after it. The badge goes last so its slot opens the line.
     */
    @ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
    private Component phaze$editTabName(Component name, PlayerInfo entry) {
        if (name == null || entry == null) {
            return name;
        }
        name = TabEditor.getInstance().styleOwnName(entry, name);
        name = phaze$colorTeammate(entry, name);
        NickHider hider = NickHider.getInstance();
        if (hider != null && hider.isEnabled()) {
            name = hider.rewrite(name);
        }
        String username = entry.getProfile().name();
        if (name != null && PhazeBadgeUtil.isPhazeUser(username)) {
            int extraSpaces = phaze$needsExtraNickHiderPadding(entry) ? 1 : 0;
            name = PhazeBadgeUtil.withBadge(name, PhazeBadgeUtil.isCodeBadgeUser(username), extraSpaces);
        }
        return name;
    }

    @Unique
    private static Component phaze$colorTeammate(PlayerInfo entry, Component name) {
        if (name == null || vorga.phazeclient.base.util.MessengerService.getInstance().getTeammates().isEmpty()) return name;
        if (!vorga.phazeclient.implement.messenger.ChatWorld.isTeammate(entry.getProfile().name())) return name;
        MutableComponent styled = name.copy();
        styled.setStyle(styled.getStyle().withColor(vorga.phazeclient.implement.messenger.ChatWorld.TEAMMATE_COLOR));
        return styled;
    }

    @WrapOperation(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V"
            ),
            require = 0
    )
    private void phaze$fadeTabFill(
            GuiGraphicsExtractor context,
            int x1,
            int y1,
            int x2,
            int y2,
            int color,
            Operation<Void> operation
    ) {
        if (ExordiumAnimationBridge.isCapturingPlayerList()) {
            ExordiumAnimationBridge.recordTabElement(PhazeGraphics.of(context), x1, y1, x2, y2);
            operation.call(context, x1, y1, x2, y2, color);
            return;
        }
        operation.call(context, x1, y1, x2, y2, phaze$applyTabFillAlpha(color));
    }

    @WrapOperation(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/PlayerFaceExtractor;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/resources/Identifier;IIIZZI)V"
            ),
            require = 0
    )
    private void phaze$fadeTabPlayerHead(
            GuiGraphicsExtractor context,
            Identifier texture,
            int x,
            int y,
            int size,
            boolean drawHat,
            boolean upsideDown,
            int color,
            Operation<Void> operation
    ) {
        if (ExordiumAnimationBridge.isCapturingPlayerList()) {
            ExordiumAnimationBridge.recordTabElement(PhazeGraphics.of(context), x, y, x + size, y + size);
        }
        // The head fades twice as fast as the text: once through its color, once as a texture.
        operation.call(context, texture, x, y, size, drawHat, upsideDown, phaze$applyTabAlpha(phaze$applyTabAlpha(color)));
    }

    @WrapOperation(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"
            ),
            require = 0
    )
    private void phaze$drawTabBadge(
            GuiGraphicsExtractor context,
            Font renderer,
            Component text,
            int x,
            int y,
            int color,
            Operation<Void> operation,
            @Local PlayerInfo entry
    ) {
        PhazeGraphics graphics = PhazeGraphics.of(context);
        ExordiumAnimationBridge.recordTabElement(
                graphics, x - 3.0F, y - 3.0F, x + renderer.width(text) + 1.0F, y + 10.0F
        );
        int fadedColor = phaze$textColor(phaze$applyTabAlpha(color));
        if (entry != null && PhazeBadgeUtil.isPhazeUser(entry.getProfile().name())) {
            boolean codeBadge = PhazeBadgeUtil.isCodeBadgeUser(entry.getProfile().name());
            PhazeBadgeUtil.drawGuiBadge(
                    graphics, x, y, PhazeBadgeUtil.TAB_BADGE_SIZE,
                    PhazeBadgeUtil.alphaWhite(fadedColor), codeBadge
            );
        }
        if (!TabEditor.getInstance().drawsNameShadow()) {
            context.text(renderer, text, x, y, fadedColor, false);
            return;
        }
        operation.call(context, renderer, text, x, y, fadedColor);
    }

    @WrapOperation(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/util/FormattedCharSequence;III)V"
            ),
            require = 0
    )
    private void phaze$fadeTabOrderedText(
            GuiGraphicsExtractor context,
            Font renderer,
            FormattedCharSequence text,
            int x,
            int y,
            int color,
            Operation<Void> operation
    ) {
        ExordiumAnimationBridge.recordTabElement(
                PhazeGraphics.of(context), x - 1.0F, y - 1.0F, x + renderer.width(text) + 1.0F, y + 10.0F
        );
        operation.call(context, renderer, text, x, y, phaze$textColor(phaze$applyTabAlpha(color)));
    }

    @WrapOperation(
            method = {"extractTablistScore", "extractPingIcon"},
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"
            ),
            require = 0
    )
    private void phaze$fadeTabGuiTexture(
            GuiGraphicsExtractor context,
            RenderPipeline pipeline,
            Identifier texture,
            int x,
            int y,
            int width,
            int height,
            Operation<Void> operation
    ) {
        ExordiumAnimationBridge.recordTabElement(PhazeGraphics.of(context), x, y, x + width, y + height);
        int tint = phaze$applyTabAlpha(0xFFFFFFFF);
        if (tint == 0xFFFFFFFF) {
            operation.call(context, pipeline, texture, x, y, width, height);
        } else {
            context.blitSprite(pipeline, texture, x, y, width, height, tint);
        }
    }

    @WrapOperation(
            method = "extractTablistScore",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;text(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"
            ),
            require = 0
    )
    private void phaze$fadeTabScoreText(
            GuiGraphicsExtractor context,
            Font renderer,
            Component text,
            int x,
            int y,
            int color,
            Operation<Void> operation
    ) {
        ExordiumAnimationBridge.recordTabElement(
                PhazeGraphics.of(context), x - 1.0F, y - 1.0F, x + renderer.width(text) + 1.0F, y + 10.0F
        );
        operation.call(context, renderer, text, x, y, phaze$textColor(phaze$applyTabAlpha(color)));
    }

    private static boolean phaze$needsExtraNickHiderPadding(PlayerInfo entry) {
        NickHider hider = NickHider.getInstance();
        if (hider == null || !hider.isEnabled()) {
            return false;
        }

        Minecraft client = Minecraft.getInstance();
        return client != null
                && client.player != null
                && entry.getProfile().id().equals(client.player.getUUID());
    }

    @Unique
    private static int phaze$applyTabAlpha(int color) {
        if (ExordiumAnimationBridge.isCapturingPlayerList()) {
            return color;
        }
        Animations module = Animations.getInstance();
        if (module == null || !module.isTabSlideEnabled()) {
            return color;
        }
        float alphaMultiplier = module.currentTabAlpha();
        if (alphaMultiplier >= 0.999F) {
            return color;
        }

        int baseAlpha = color >>> 24;
        if (baseAlpha == 0 && (color & 0x00FFFFFF) != 0) {
            baseAlpha = 0xFF;
        }
        int scaledAlpha = Math.max(0, Math.min(255, Math.round(baseAlpha * alphaMultiplier)));
        return (color & 0x00FFFFFF) | (scaledAlpha << 24);
    }

    @Unique
    private static int phaze$applyTabFillAlpha(int color) {
        // The animation may fade text, heads and icons, but the vanilla TAB
        // background must keep its original opacity throughout the motion.
        // Returning the existing color is also the cheapest possible path:
        // no extra fill, framebuffer or blend-state pass.
        return color;
    }

    /** Text colors whose alpha is below 4 are drawn opaque, as the tab list always did. */
    @Unique
    private static int phaze$textColor(int color) {
        return (color & 0xFC000000) == 0 ? color | 0xFF000000 : color;
    }
}
