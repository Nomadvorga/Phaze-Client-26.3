package vorga.phazeclient.mixins.sodium;

import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.graphics.Animations;

@Mixin(targets = "net.caffeinemc.mods.sodium.client.gui.options.control.SliderControl$SliderControlElement", remap = false)
public abstract class SodiumSliderDragCursorMixin {
    @Inject(method = "mouseDragged", at = @At("HEAD"), require = 0, remap = false)
    private void phaze$cursorOnDrag(MouseButtonEvent event, double deltaX, double deltaY, CallbackInfoReturnable<Boolean> cir) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        CursorManager.notifyScroll(1.0, 0.0);
    }
}
