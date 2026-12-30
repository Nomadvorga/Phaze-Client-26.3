package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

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
import vorga.phazeclient.implement.features.modules.graphics.Animations;
import vorga.phazeclient.implement.features.modules.chat.ChatHelper;
import vorga.phazeclient.implement.features.modules.chat.MentionHighlight;
import vorga.phazeclient.implement.features.modules.chat.NickHider;
import vorga.phazeclient.implement.features.modules.chat.Translator;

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

@Mixin(ChatComponent.class)
public abstract class ChatHudMixin implements ChatAnimationFrameAccess, ChatHelper.HoveredMessage {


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
    private double getScale() {
        throw new AssertionError();
    }

    @Override
    public Component phaze$messageAt(double mouseX, double mouseY) {
        if (ChatHelper.getInstance().isHidden()) return null;
        float scale = (float) getScale();
        if (scale <= 0 || mouseX < 0 || mouseX > getWidth() + 8 * scale) return null;
        double bottom = Math.floor((minecraft.getWindow().getGuiScaledHeight() - 40) / scale);
        int row = (int) Math.floor((bottom - mouseY / scale) / getLineHeight());
        if (row < 0 || row >= ((ChatComponent) (Object) this).getLinesPerPage()) return null;
        int target = row + chatScrollbarPos;
        if (target < 0 || target >= trimmedMessages.size()) return null;
        return trimmedMessages.get(target).parent().content();
    }

    @Inject(method = "getHeight()I", at = @At("RETURN"), cancellable = true)
    private void phaze$tallChat(CallbackInfoReturnable<Integer> ci) {
        ChatHelper helper = ChatHelper.getInstance();
        if (helper.isEnabled() && helper.tallChat.isValue() && ((ChatComponent) (Object) this).isChatFocused()) {
            ci.setReturnValue(Math.max(getLineHeight(), (int) ((minecraft.getWindow().getGuiScaledHeight() - 48) / getScale())));
        }
    }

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
    @Unique private ChatComponent.ChatGraphicsAccess phaze$surface;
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


    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$filterIncoming(Component message, MessageSignature signature, GuiMessageSource source,
                                      GuiMessageTag tag, CallbackInfo ci) {
        if (ChatHelper.getInstance().discard(message)) ci.cancel();
    }

    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/chat/GuiMessage;<init>(ILnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V"), index = 1, require = 1)
    private Component phaze$formatIncoming(Component text) {
        return ChatHelper.getInstance().formatMessage((ChatComponent) (Object) this, text);
    }

    @Inject(method = "addMessage(Lnet/minecraft/network/chat/Component;Lnet/minecraft/network/chat/MessageSignature;Lnet/minecraft/client/multiplayer/chat/GuiMessageSource;Lnet/minecraft/client/multiplayer/chat/GuiMessageTag;)V",
            at = @At("TAIL"), require = 1)
    private void phaze$translateIncoming(Component message, MessageSignature signature, GuiMessageSource source,
                                         GuiMessageTag tag, CallbackInfo ci, @Local GuiMessage line) {
        Translator.getInstance().onIncomingChat(message, line);
    }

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


    @Inject(
            method = "addMessageToQueue(Lnet/minecraft/client/multiplayer/chat/GuiMessage;)V",
            at = @At("TAIL")
    )
    private void phaze$stampMessageArrival(GuiMessage line, CallbackInfo ci) {
        phaze$lastMessageNanos = System.nanoTime();
        if (!trimmedMessages.isEmpty()) {
            phaze$latestAddedTick = trimmedMessages.get(0).addedTime();
        }
        ExordiumAnimationBridge.requestImmediateCapture(ExordiumAnimationBridge.CHAT);
    }

    @Inject(method = "extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;Lnet/minecraft/client/gui/Font;IIILnet/minecraft/client/gui/components/ChatComponent$DisplayMode;Z)V",
            at = @At("HEAD"))
    private void phaze$prepareFrame(GuiGraphicsExtractor context, Font font, int currentTick, int mouseX, int mouseY,
                                    ChatComponent.DisplayMode displayMode, boolean changeCursorOnInsertions, CallbackInfo ci) {
        phaze$tickAnimationFrame();
    }

    @Override public boolean phaze$shouldShiftChatLine(GuiMessage.Line line) { return phaze$shouldShift(line); }
    @Override public boolean phaze$isLatestChatLine(GuiMessage.Line line) { return line != null && line.addedTime() == phaze$latestAddedTick; }
    @Override public float phaze$getChatFrameDx() { return phaze$frameDx; }
    @Override public float phaze$getChatFrameDy() { return phaze$frameDy; }
    @Override public boolean phaze$shouldDrawChatBadge(GuiMessage.Line line) { return line != null && PhazeBadgeUtil.badgeAt(line.content()) != PhazeBadgeUtil.NO_BADGE; }
    @Override public boolean phaze$isCodeBadge(GuiMessage.Line line) { return line != null && PhazeBadgeUtil.badgeAt(line.content()) == PhazeBadgeUtil.CODE_BADGE; }

    @Inject(method = "clearMessages", at = @At("HEAD"), require = 1)
    private void phaze$clearStacks(boolean history, CallbackInfo ci) {
        ChatHelper.getInstance().clearStacks();
        Translator.getInstance().deactivate();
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

        ChatHelper chat = ChatHelper.getInstance();
        if ((chat.isEnabled() ? chat.smooth.isValue() : module.isChatSmoothScrollEnabled())
                && !ChatScrollState.suppressSlide
                && chatScrollbarPos == 0) {
            boolean left = module.isChatMessageSlideLeft();
            float fadeMs = left ? module.chatLeftSlideFadeMs() : module.chatSlideFadeMs();
            if (chat.isEnabled()) fadeMs = (left ? 4000f : 1000f) / Math.max(1f, chat.smoothSpeed.getValue());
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
                1.0F,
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

    @WrapMethod(method = PHAZE_EXTRACT_LINES, require = 1)
    private void phaze$withLineSurface(ChatComponent.ChatGraphicsAccess graphics, int screenHeight, int ticks,
                                       ChatComponent.DisplayMode displayMode, Operation<Void> original) {
        if (ChatHelper.getInstance().isHidden()) return;
        ChatComponent.ChatGraphicsAccess previous = phaze$surface;
        phaze$surface = graphics;
        try {
            original.call(graphics, screenHeight, ticks, displayMode);
        } finally {
            phaze$surface = previous;
        }
    }

    @WrapOperation(method = "forEachLine", at = @At(value = "INVOKE", target = PHAZE_LINE_ACCEPT), require = 1)
    private void phaze$shiftLine(@org.spongepowered.asm.mixin.injection.Coerce Object consumer, GuiMessage.Line line, int index, float opacity,
                                  Operation<Void> original) {
        ChatComponent.ChatGraphicsAccess surface = phaze$surface;
        boolean shifted = surface != null && phaze$shouldShift(line);
        int dx = Math.round(phaze$frameDx);
        int dy = Math.round(phaze$frameDy);
        if (shifted) surface.updatePose(pose -> pose.translate(dx, dy));
        try {
            original.call(consumer, line, index, opacity);
        } finally {
            if (shifted) surface.updatePose(pose -> pose.translate(-dx, -dy));
        }
    }
}
