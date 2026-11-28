package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.HudCursorRelay;
import vorga.phazeclient.implement.features.modules.other.Animations;
import vorga.phazeclient.implement.features.modules.other.StreamerMode;

/**
 * Slides the chat-screen input field (the box at the bottom of the screen
 * when the player presses T / / ) up from {@code FADE_OFFSET} pixels below
 * its rest position whenever the chat is opened. Uses the same back-out
 * cubic curve as the ChatAnimation reference mod (c1=1.70158), giving a
 * subtle spring overshoot near the end. Speed is intentionally not exposed
 * to the user - this is a pure feel-good polish animation, fixed at
 * {@code FADE_TIME=170} ms regardless of the {@code Chat Scroll Speed}
 * slider.
 *
 * <p>The translate is applied around vanilla's input-box background {@code fill}
 * and around the screen's widget extraction, which draws the input field, so it
 * covers exactly the input field + its background, without touching the chat
 * history extracted between the two or the command suggestions drawn after.
 */
@Mixin(ChatScreen.class)
public abstract class ChatScreenInputFieldMixin {
    @Shadow protected EditBox input;

    /** Fade duration, ms. Hardcoded per ChatAnimation reference. */
    @Unique private static final float FADE_TIME = 170.0F;
    /** Vertical travel at scale 1080p, in GUI px. */
    @Unique private static final float FADE_OFFSET = 8.0F;
    /** Back-out cubic coefficient (the standard easing magic number). */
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
        // Stamp the open time on the first render frame after the screen
        // becomes active (or after the last close, see phaze$onRemoved).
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

        // Reverse-form back-out cubic: at alpha=1 (t=0) we sit at +1 of
        // FADE_OFFSET; at alpha=0 (t=FADE_TIME) we sit at 0; with a brief
        // negative (overshoot) excursion near the end thanks to the
        // (C3*a^3 - C1*a^2) shape.
        float modifiedAlpha = C3 * alpha * alpha * alpha - C1 * alpha * alpha;
        return modifiedAlpha * FADE_OFFSET * screenFactor;
    }

    // The input bar and the input field slide together. The chat history is extracted between them
    // and stays where it is, so the pose is moved around each of the two separately.
    @WrapOperation(
            method = "extractRenderState",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;fill(IIIII)V")
    )
    private void phaze$slideInputBar(GuiGraphicsExtractor context, int x0, int y0, int x1, int y1, int color,
                                     Operation<Void> original) {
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
        // Reset so the next open re-triggers the slide.
        phaze$wasOpenedLastFrame = false;
    }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void phaze$applyHudEditorCursor(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (Animations.getInstance().isDynamicCursorEnabled()) {
            HudCursorRelay.apply();
        }
    }

    /**
     * Stash for the original text between the StreamerMode HEAD swap
     * and TAIL restore on the chat-input render call. {@code null}
     * when no swap happened on the current frame.
     */
    @Unique
    private String phaze$savedChatText = null;

    /**
     * The input field is drawn with the screen's widgets. Around that call the field slides with the
     * input bar, and its text is swapped for one frame so the StreamerMode password mask actually
     * shows on screen. The swap bypasses {@code setValue} (which would notify the responder and
     * trigger a Brigadier re-parse on the masked text) by writing directly to the field's text; the
     * original text is restored right after the call so the suggestor parse sees the user's actual
     * input.
     *
     * <p>Only the chat-input goes through this mixin because that is the only {@code EditBox} where
     * a slash-command can carry a password. Other text fields (server names, book editor, etc.) are
     * untouched.
     */
    @WrapOperation(
            method = "extractRenderState",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/screens/Screen;extractRenderState(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIF)V"
            )
    )
    private void phaze$maskedChatRender(Screen screen, GuiGraphicsExtractor context, int mouseX, int mouseY, float delta,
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
                    // Last-ditch: setValue restores even if we can't
                    // touch the field directly, at the cost of one
                    // spurious responder callback.
                    chatField.setValue(original);
                }
            }
        }
    }

    /** The field holding an {@code EditBox}'s text, resolved on the first masked frame. */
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
