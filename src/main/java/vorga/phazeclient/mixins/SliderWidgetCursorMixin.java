package vorga.phazeclient.mixins;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.AbstractSliderButton;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.graphics.Animations;

@Mixin(AbstractSliderButton.class)
public abstract class SliderWidgetCursorMixin {

    @Inject(method = "onClick", at = @At("HEAD"), require = 0)
    private void phaze$cursorOnClick(MouseButtonEvent event, boolean doubleClick, CallbackInfo ci) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        CursorManager.beginDrag(CursorManager.SHAPE_HRESIZE);
    }

    @Inject(method = "onRelease", at = @At("HEAD"), require = 0)
    private void phaze$cursorOnRelease(MouseButtonEvent event, CallbackInfo ci) {
        CursorManager.endDrag();
    }
}
