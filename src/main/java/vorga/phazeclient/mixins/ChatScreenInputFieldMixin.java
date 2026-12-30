package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.HudCursorRelay;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.implement.features.modules.chat.ChatHelper;
import vorga.phazeclient.implement.features.modules.graphics.Animations;
import vorga.phazeclient.implement.features.modules.chat.StreamerMode;

@Mixin(ChatScreen.class)
public abstract class ChatScreenInputFieldMixin {
    @Shadow protected EditBox input;

    @ModifyArg(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/EditBox;setMaxLength(I)V"), index = 0)
    private int phaze$localLength(int original) {
        return ChatHelper.getInstance().longInputAllowed() ? 10000 : original;
    }

    @WrapOperation(method = "normalizeChatMessage", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/StringUtil;trimChatMessage(Ljava/lang/String;)Ljava/lang/String;"))
    private String phaze$normalizeInput(String value, Operation<String> vanilla) {
        ChatHelper helper = ChatHelper.getInstance();
        String normalized = helper.longInputAllowed() && value.length() <= 10000 ? value : vanilla.call(value);
        return helper.filterOutgoing(normalized);
    }

    @ModifyExpressionValue(method = "keyPressed", at = @At(value = "FIELD", target = "Lnet/minecraft/client/gui/screens/ChatScreen;closeOnSubmit:Z"))
    private boolean phaze$closeOnSubmit(boolean original) {
        ChatHelper helper = ChatHelper.getInstance();
        return original && !(helper.isEnabled() && helper.keepOpen.isValue() && Minecraft.getInstance().gui.screen() == (Object) this);
    }

    @Inject(method = "mouseClicked", at = @At("HEAD"), cancellable = true)
    private void phaze$copyByClick(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> ci) {
        ChatHelper helper = ChatHelper.getInstance();
        if (KeyCodes.fromMouseButton(event.button()) == KeyCodes.MOUSE_BUTTON_RIGHT && helper.rightClick.isValue()
                && helper.copyMessage(event.x(), event.y(), false)) ci.setReturnValue(true);
    }

    @Inject(method = "keyPressed", at = @At("HEAD"), cancellable = true)
    private void phaze$copyByKey(KeyEvent event, CallbackInfoReturnable<Boolean> ci) {
        ChatHelper helper = ChatHelper.getInstance();
        int key = KeyCodes.fromScancode(event.key());
        boolean debug = helper.debugCopyKey.getKey() == key;
        if (key < 0 || (!debug && helper.copyKey.getKey() != key)) return;
        Minecraft client = Minecraft.getInstance();
        if (helper.copyMessage(client.mouseHandler.getScaledXPos(client.getWindow()),
                client.mouseHandler.getScaledYPos(client.getWindow()), debug)) ci.setReturnValue(true);
    }

    @Inject(method = "mouseClicked", at = @At("RETURN"))
    private void phaze$armChatDrag(MouseButtonEvent event, boolean doubleClick, CallbackInfoReturnable<Boolean> cir) {
        if (KeyCodes.fromMouseButton(event.button()) != KeyCodes.MOUSE_BUTTON_LEFT
                || input == null || !input.isMouseOver(event.x(), event.y())) return;
        ChatScreen screen = (ChatScreen) (Object) this;
        screen.setFocused(input);
        screen.setDragging(true);
    }

    @Unique private static final float FADE_TIME = 170.0F;
    @Unique private static final float FADE_OFFSET = 8.0F;
    @Unique private static final float C1 = 1.70158F;
    @Unique private static final float C3 = C1 + 1.0F;

    @Unique private boolean phaze$wasOpenedLastFrame = false;
    @Unique private long phaze$lastOpenNanos = 0L;
    @Unique private float phaze$displacement = 0.0F;

    @Unique
    private float phaze$calculateDisplacement() {
        Animations module = Animations.getInstance();
        if (module == null || !module.isSmoothInputFieldEnabled()) {
            return 0.0F;
        }
        Minecraft client = Minecraft.getInstance();
        if (client == null) {
            return 0.0F;
        }
        if (!phaze$wasOpenedLastFrame
                && client.player != null
                && !client.player.isSleeping()) {
            phaze$wasOpenedLastFrame = true;
            phaze$lastOpenNanos = System.nanoTime();
        }

        float screenFactor = client.getWindow().getScreenHeight() / 1080.0F;
        float elapsedMs = (System.nanoTime() - phaze$lastOpenNanos) / 1_000_000.0F;
        if (elapsedMs > FADE_TIME) elapsedMs = FADE_TIME;
        float alpha = 1.0F - (elapsedMs / FADE_TIME);

        float modifiedAlpha = C3 * alpha * alpha * alpha - C1 * alpha * alpha;
        return modifiedAlpha * FADE_OFFSET * screenFactor;
    }

    @WrapOperation(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V")
    )
    private void phaze$slideInputBar(GuiGraphicsExtractor context, int x0, int y0, int x1, int y1, int color,
                                     Operation<Void> original) {
        ChatHelper helper = ChatHelper.getInstance();
        if (helper.isEnabled()) {
            int alpha = Math.min(255, Math.round((color >>> 24) * helper.inputOpacity.getValue() / 5f));
            color = (alpha << 24) | (color & 0xFFFFFF);
        }
        phaze$displacement = phaze$calculateDisplacement();
        if (phaze$displacement == 0.0F) {
            original.call(context, x0, y0, x1, y1, color);
            return;
        }
        context.pose().pushMatrix();
        context.pose().translate(0.0F, phaze$displacement);
        try {
            original.call(context, x0, y0, x1, y1, color);
        } finally {
            context.pose().popMatrix();
        }
    }

    @Inject(method = "removed", at = @At("HEAD"))
    private void phaze$onRemoved(CallbackInfo ci) {
        phaze$wasOpenedLastFrame = false;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void phaze$applyHudEditorCursor(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            HudCursorRelay.apply();
        }
    }

    @Unique
    private String phaze$savedChatText = null;

    @WrapOperation(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"
            )
    )
    private void phaze$maskedChatRender(ChatScreen screen, GuiGraphicsExtractor context, int mouseX, int mouseY, float delta,
                                        Operation<Void> operation) {
        EditBox chatField = this.input;
        StreamerMode streamer = StreamerMode.getInstance();
        String original = chatField.getValue();
        boolean swap = streamer != null
                && streamer.isHidePasswordsEnabled()
                && original != null
                && !original.isEmpty()
                && original.charAt(0) == '/';
        String masked = swap ? StreamerMode.maskPasswordIfMatching(original) : null;
        boolean didSwap = masked != null && !masked.equals(original);
        java.lang.reflect.Field textField = null;
        if (didSwap) {
            try {
                textField = phaze$resolveTextField();
                textField.set(chatField, masked);
            } catch (Throwable ignored) {
                didSwap = false;
            }
        }
        boolean slid = phaze$displacement != 0.0F;
        if (slid) {
            context.pose().pushMatrix();
            context.pose().translate(0.0F, phaze$displacement);
        }
        try {
            operation.call(screen, context, mouseX, mouseY, delta);
        } finally {
            if (slid) {
                context.pose().popMatrix();
            }
            if (didSwap) {
                try {
                    textField.set(chatField, original);
                } catch (Throwable ignored) {
                    chatField.setValue(original);
                }
            }
        }
    }

    @Unique
    private static java.lang.reflect.Field phaze$cachedTextField = null;

    @Unique
    private static java.lang.reflect.Field phaze$resolveTextField() throws NoSuchFieldException {
        java.lang.reflect.Field f = phaze$cachedTextField;
        if (f != null) return f;
        java.lang.reflect.Field candidate = EditBox.class.getDeclaredField("value");
        candidate.setAccessible(true);
        phaze$cachedTextField = candidate;
        return candidate;
    }
}
