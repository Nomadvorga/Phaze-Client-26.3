/*
 * Adapted from screencopy by ImUrX (https://github.com/ImUrX/screencopy).
 *
 * Copyright (c) 2021 ImUrX contributors
 * Licensed under the MIT License - see THIRD_PARTY_LICENSES.md
 * at the project root for the full notice.
 */
package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import com.mojang.blaze3d.platform.NativeImage;
import vorga.phazeclient.base.util.Lang;
import vorga.phazeclient.implement.features.modules.other.ChatHelper;

import java.util.function.Consumer;
import net.minecraft.client.Screenshot;
import net.minecraft.network.chat.Component;

/**
 * Screencopy path inside {@link
 * vorga.phazeclient.implement.features.modules.other.ChatHelper}.
 * Hooks the callback vanilla runs once the framebuffer has been read
 * back - that's the earliest spot where we have a fully populated
 * {@link NativeImage} but the disk write hasn't happened yet, so we
 * can mirror the bitmap onto the system clipboard while leaving the
 * vanilla disk save intact.
 *
 * <p>The mixin is purely a forwarder: it checks
 * {@link ChatHelper#shouldCopyScreenshot()} and delegates the actual
 * clipboard work to the module - so module-level disable, profile
 * reload, and config save all "just work" without the mixin needing
 * to know any of that. Disk save is never cancelled; we always let
 * vanilla finish writing the {@code .png} so the user keeps a local
 * copy alongside the clipboard push.
 */
@Mixin(Screenshot.class)
public abstract class ScreenshotRecorderScreencopyMixin {

    @ModifyArg(
            method = "grab(Ljava/io/File;Ljava/lang/String;Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Screenshot;takeScreenshot(Lcom/mojang/blaze3d/pipeline/RenderTarget;ILjava/util/function/Consumer;)V"),
            index = 2
    )
    private static Consumer<NativeImage> phaze$screencopyBeforeSave(Consumer<NativeImage> save,
                                                                    @Local(argsOnly = true) Consumer<Component> messageReceiver) {
        return image -> {
            ChatHelper helper = ChatHelper.getInstance();
            if (image != null && helper != null && helper.shouldCopyScreenshot()) {
                try {
                    helper.copyImageToClipboardAsync(image, messageReceiver);
                } catch (Throwable t) {
                    if (messageReceiver != null) {
                        messageReceiver.accept(Component.literal((Lang.RU.equals(Lang.getActive())
                                ? "Screencopy: не удалось скопировать изображение: "
                                : "Screencopy failed: ") + t.getClass().getSimpleName()));
                    }
                }
            }
            save.accept(image);
        };
    }
}
