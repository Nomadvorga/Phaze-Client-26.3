package vorga.phazeclient.mixins;

import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(NativeImage.class)
public interface NativeImageSetColorInvoker {

    @Invoker("setPixelABGR")
    void phaze$invokeSetColor(int x, int y, int color);
}
