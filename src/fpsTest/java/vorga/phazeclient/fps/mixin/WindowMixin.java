package vorga.phazeclient.fps.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Uses the native applied state, including Windows borderless fullscreen. */
@Mixin(Window.class)
public interface WindowMixin {
    @Invoker("isWindowFullscreen")
    boolean phazeFps$isFullscreen();
}
