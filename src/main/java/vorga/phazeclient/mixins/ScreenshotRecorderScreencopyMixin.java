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
