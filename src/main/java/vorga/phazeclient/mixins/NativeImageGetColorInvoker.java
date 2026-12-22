package vorga.phazeclient.mixins;

import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(NativeImage.class)
public interface NativeImageGetColorInvoker {

    @Invoker("getPixelABGR")
    int phaze$invokeGetColor(int x, int y);
}
