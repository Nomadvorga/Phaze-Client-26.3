package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.other.Animations;

@Mixin(EditBox.class)
public abstract class TextFieldWidgetMixin {

    @Inject(method = "onDrag", at = @At("HEAD"))
    private void phaze$focusDrag(net.minecraft.client.input.MouseButtonEvent event, double dx, double dy, CallbackInfo ci) {
        EditBox field = (EditBox) (Object) this;
        if (vorga.phazeclient.base.util.input.KeyCodes.fromMouseButton(event.button()) == 0 && field.active && field.visible && !field.isFocused()
                && Animations.getInstance().isComfortableTextSelectionEnabled()) field.setFocused(true);
    }

    @Inject(method = "extractWidgetRenderState", at = @At("TAIL"))
    private void phaze$cursorRequestBeam(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!Animations.getInstance().isDynamicCursorEnabled()) {
            return;
        }
        EditBox self = (EditBox) (Object) this;
        if (!self.visible || !self.active) {
            return;
        }
        int x = self.getX();
        int y = self.getY();
        int w = self.getWidth();
        int h = self.getHeight();
        if (mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h) {
            CursorManager.requestBeam();
        }
    }
}
