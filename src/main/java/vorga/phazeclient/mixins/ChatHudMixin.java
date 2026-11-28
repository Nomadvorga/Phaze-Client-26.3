package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.base.util.PhazeBadgeUtil;
import vorga.phazeclient.base.util.animation.Interpolation;
import vorga.phazeclient.api.system.hud.ChatAnimationFrameAccess;
import vorga.phazeclient.api.system.hud.ExordiumAnimationBridge;
import vorga.phazeclient.helpers.ChatScrollState;
import vorga.phazeclient.implement.features.modules.other.Animations;
import vorga.phazeclient.implement.features.modules.other.ChatHelper;
import vorga.phazeclient.implement.features.modules.other.MentionHighlight;
import vorga.phazeclient.implement.features.modules.other.NickHider;
import vorga.phazeclient.implement.features.modules.other.Translator;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;

/**
 * Consolidated mixin for {@link ChatComponent}: Collapse, FadeIn, HistoryLimit,
 * MentionHighlight, MessageSlide, NickHider and Translator. The shadowed fields
 * belong to MessageSlide. The chat badge is drawn by {@code ChatLineBadgeMixin},
 * on the surfaces the lines are extracted to. {@code ChatHudAccessor} (interface)
 * stays as a separate file because Mixin doesn't allow merging accessor
 * interfaces with class-form mixins.
 */
@Mixin(ChatComponent.class)
public abstract class ChatHudMixin implements ChatAnimationFrameAccess {

    // ---------------------------------------------------------------
    // ChatHudMessageSlideMixin: shadows + unique state
    // ---------------------------------------------------------------

    @Shadow private int chatScrollbarPos;

    @Shadow @Final private List<GuiMessage.Line> trimmedMessages;

    @Shadow @Final private Minecraft minecraft;

    @Shadow
    private int getLineHeight() {
        throw new AssertionError();
    }

    @Shadow
    private int getWidth() {
        throw new AssertionError();
    }

    @Shadow
    public abstract boolean isChatFocused();

    @Shadow
    private void addMessage(Component contents, MessageSignature signature, GuiMessageSource source, GuiMessageTag tag) {
        throw new AssertionError();
    }

    @Unique private static final float UP_DISPLACEMENT_SCALE = 0.2F;
    @Unique private static final float LEFT_DISPLACEMENT_SCALE = 1.0F;

    @Unique private long phaze$lastMessageNanos = 0L;
    @Unique private int phaze$latestAddedTick = Integer.MIN_VALUE;

    @Unique private float phaze$frameDx = 0.0F;
    @Unique private float phaze$frameDy = 0.0F;
    @Unique private boolean phaze$frameActive = false;
    /** The surface the lines are being extracted to, and whether the line in progress was moved on it. */
    @Unique private ChatComponent.ChatGraphicsAccess phaze$surface;
    @Unique private boolean phaze$lineShifted;

    // ---------------------------------------------------------------
    // ChatHudNickHiderMixin + MentionHighlight (combined HEAD)
    // ---------------------------------------------------------------
    // Order matters: MentionHighlight must see the ORIGINAL text so
    // it can match against the player's real username; only AFTER the
    // mention has been processed do we let NickHider replace the
    // username with the user's configured stand-in. The previous
    // setup ran the two as separate {@code @ModifyVariable} hooks at
    // the same HEAD point - the order between sibling ModifyVariable
    // hooks is undefined per Mixin spec, and on the user's machine it
    // happened to land NickHider first, which silently stripped the
    // username before MentionHighlight could match it. Combining the
    // two into a single hook (mention → hide) guarantees the order
    // and fixes the "ping doesn't fire when other players say my
    // name" bug.

    @ModifyVariable(
            method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("HEAD"),
            argsOnly = true
    )
    private Component phaze$mentionThenHide(Component original) {
        if (PhazeBadgeUtil.hasBadge(original)) {
            return original;
        }

        Component afterMention = original;
        MentionHighlight mention = MentionHighlight.getInstance();
        if (mention != null && mention.isEnabled()) {
            afterMention = mention.processIncoming(original);
        }
        String sender = PhazeBadgeUtil.extractChatSender(afterMention != null ? afterMention.getString() : null);
        NickHider hider = NickHider.getInstance();
        Component result = hider == null ? afterMention : hider.rewrite(afterMention);

        if (sender != null && PhazeBadgeUtil.isPhazeUser(sender)) {
            return PhazeBadgeUtil.withChatBadge(result, sender, PhazeBadgeUtil.isCodeBadgeUser(sender));
        }
        return result;
    }

    // ---------------------------------------------------------------
    // ChatHudCollapseMixin
    // ---------------------------------------------------------------

    @Inject(
            method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("HEAD"),
            cancellable = true
    )
    private void phaze$collapseRepeats(Component message, MessageSignature signature, GuiMessageSource source,
                                       GuiMessageTag indicator, CallbackInfo ci) {
        ChatHelper helper = ChatHelper.getInstance();
        if (helper == null || !helper.isEnabled() || helper.isBypassActive()) {
            return;
        }

        ChatComponent hud = (ChatComponent) (Object) this;
        Component replacement = helper.tryCollapse(hud, message);
        if (replacement == null) {
            return;
        }

        ci.cancel();
        // A collapsed row is re-added as an unsigned system line of the same source.
        GuiMessageTag tag = this.minecraft.hasSingleplayerServer() ? GuiMessageTag.systemSinglePlayer() : GuiMessageTag.system();
        helper.runWithBypass(() -> this.addMessage(replacement, null, source, tag));
    }

    // ---------------------------------------------------------------
    // ChatHudTranslatorMixin
    // ---------------------------------------------------------------

    @Inject(
            method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("HEAD")
    )
    private void phaze$translateIncoming(Component message, MessageSignature signature, GuiMessageSource source,
                                         GuiMessageTag indicator, CallbackInfo ci) {
        Translator translator = Translator.getInstance();
        if (translator == null || !translator.isEnabled() || translator.isBypassActive()) {
            return;
        }
        translator.onIncomingChat(message, signature);
    }

    // ---------------------------------------------------------------
    // ChatHudFadeInMixin
    // ---------------------------------------------------------------

    /** Only the unfocused chat fades by message age; an open chat shows every line at full alpha. */
    @ModifyExpressionValue(method = "forEachLine", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/ChatComponent$AlphaCalculator;calculate(Lnet/minecraft/client/multiplayer/chat/GuiMessage$Line;)F"))
    private float phaze$applyFadeIn(float original, @Local GuiMessage.Line message) {
        Animations module = Animations.getInstance();
        if (module == null || !module.isChatFadeEnabled() || isChatFocused()) {
            return original;
        }
        float fadeIn = module.computeChatFadeInMultiplier(this.minecraft.gui.hud.getGuiTicks() - message.addedTime());
        return fadeIn >= 1.0F ? original : original * fadeIn;
    }

    // ---------------------------------------------------------------
    // ChatHudHistoryLimitMixin
    // ---------------------------------------------------------------

    @ModifyExpressionValue(
            method = {
                    "addMessageToDisplayQueue",
                    "addMessageToQueue(Lnet/minecraft/client/multiplayer/chat/GuiMessage;)V",
                    "addRecentChat"
            },
            at = @At(value = "CONSTANT", args = "intValue=100")
    )
    private int phaze$expandHistoryLimit(int original) {
        ChatHelper helper = ChatHelper.getInstance();
        if (helper == null) {
            return original;
        }
        return helper.getChatHistoryLimit();
    }

    // ---------------------------------------------------------------
    // ChatHudMessageSlideMixin: arrival stamp + per-frame compute
    // ---------------------------------------------------------------

    @Inject(
            method = "addMessageToQueue(Lnet/minecraft/client/multiplayer/chat/GuiMessage;)V",
            at = @At("TAIL")
    )
    private void phaze$stampMessageArrival(GuiMessage line, CallbackInfo ci) {
        phaze$lastMessageNanos = System.nanoTime();
        if (!trimmedMessages.isEmpty()) {
            phaze$latestAddedTick = trimmedMessages.get(0).addedTime();
        }
        // Do not wait for Exordium's component FPS cooldown: the next HUD
        // frame captures the new row once, then the animation uses that cache.
        ExordiumAnimationBridge.requestImmediateCapture(ExordiumAnimationBridge.CHAT);
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V",
            at = @At("HEAD"))
    private void phaze$prepareFrame(GuiGraphicsExtractor context, Font font, int currentTick, int mouseX, int mouseY,
                                    ChatComponent.DisplayMode displayMode, boolean changeCursorOnInsertions, CallbackInfo ci) {
        phaze$tickAnimationFrame();
    }

    @Override
    public void phaze$tickAnimationFrame() {
        phaze$frameActive = false;
        phaze$frameDx = 0.0F;
        phaze$frameDy = 0.0F;

        Animations module = Animations.getInstance();
        if (module == null || phaze$lastMessageNanos == 0L) {
            ExordiumAnimationBridge.updateChatAnimation(0.0F, 0.0F, 1.0F, false);
            return;
        }

        float lifetimeMs = (System.nanoTime() - phaze$lastMessageNanos) / 1_000_000.0F;

        // Vanilla-facing Chat Fade uses four 20 TPS steps. The cached row is
        // instead multiplied continuously between the same endpoints, keeping
        // the same ~200 ms duration without visible 20/30 FPS stepping.
        float cachedRowAlpha = 1.0F;
        if (module.isChatFadeEnabled() && lifetimeMs < 200.0F) {
            cachedRowAlpha = Math.max(0.0F, Math.min(1.0F, (lifetimeMs + 50.0F) / 200.0F));
        }

        if (module.isChatSmoothScrollEnabled()
                && !ChatScrollState.suppressSlide
                && chatScrollbarPos == 0) {
            boolean left = module.isChatMessageSlideLeft();
            float fadeMs = left ? module.chatLeftSlideFadeMs() : module.chatSlideFadeMs();
            if (fadeMs > 0.0F && lifetimeMs < fadeMs) {
                float alpha = lifetimeMs / fadeMs;
                if (alpha < 0.0F) alpha = 0.0F;
                if (alpha > 1.0F) alpha = 1.0F;

                if (left) {
                    float maxLeft = getWidth() * LEFT_DISPLACEMENT_SCALE;
                    Interpolation interp = module.getChatLeftInterpolation();
                    float shaped = (float) interp.interpolate(alpha);
                    phaze$frameDx = -maxLeft * (1.0F - shaped);
                    phaze$frameDy = 0.0F;
                    phaze$frameActive = Math.abs(phaze$frameDx) >= 1.0F;
                } else {
                    float maxUp = getLineHeight() * UP_DISPLACEMENT_SCALE;
                    phaze$frameDx = 0.0F;
                    phaze$frameDy = Math.round(maxUp * (1.0F - alpha));
                    phaze$frameActive = phaze$frameDy >= 1.0F;
                }
            }
        }

        ExordiumAnimationBridge.updateChatAnimation(
                phaze$frameDx,
                phaze$frameDy,
                cachedRowAlpha,
                phaze$frameActive
        );
    }

    @Unique
    private boolean phaze$shouldShift(GuiMessage.Line visible) {
        return phaze$frameActive
                && visible != null
                && visible.addedTime() == phaze$latestAddedTick;
    }

    private static final String PHAZE_EXTRACT_LINES =
            "extractRenderState(Lnet/minecraft/client/gui/components/ChatComponent$ChatGraphicsAccess;IILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;)V";
    private static final String PHAZE_LINE_ACCEPT =
            "Lnet/minecraft/client/gui/components/ChatComponent$LineConsumer;accept(Lnet/minecraft/client/multiplayer/chat/GuiMessage$Line;IF)V";

    @Inject(method = PHAZE_EXTRACT_LINES, at = @At("HEAD"))
    private void phaze$beginLines(ChatComponent.ChatGraphicsAccess graphics, int screenHeight, int ticks,
                                  ChatComponent.DisplayMode displayMode, CallbackInfo ci) {
        phaze$surface = graphics;
    }

    @Inject(method = PHAZE_EXTRACT_LINES, at = @At("RETURN"))
    private void phaze$endLines(CallbackInfo ci) {
        phaze$surface = null;
    }

    /**
     * Everything a line draws (background, text, tag) goes through its consumer, in the chat's scaled
     * pose: the newest message is moved as a whole by moving that pose around the call.
     */
    @Inject(method = "forEachLine", at = @At(value = "INVOKE", target = PHAZE_LINE_ACCEPT))
    private void phaze$shiftLine(CallbackInfoReturnable<Integer> cir, @Local GuiMessage.Line line) {
        if (phaze$surface == null || !phaze$shouldShift(line)) {
            return;
        }
        int dx = Math.round(phaze$frameDx);
        int dy = Math.round(phaze$frameDy);
        phaze$surface.updatePose(pose -> pose.translate(dx, dy));
        phaze$lineShifted = true;
    }

    @Inject(method = "forEachLine", at = @At(value = "INVOKE", target = PHAZE_LINE_ACCEPT, shift = At.Shift.AFTER))
    private void phaze$unshiftLine(CallbackInfoReturnable<Integer> cir) {
        if (!phaze$lineShifted) {
            return;
        }
        phaze$lineShifted = false;
        if (phaze$surface != null) {
            int dx = Math.round(phaze$frameDx);
            int dy = Math.round(phaze$frameDy);
            phaze$surface.updatePose(pose -> pose.translate(-dx, -dy));
        }
    }
}
