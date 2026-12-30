package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.graphics.Animations;

@Mixin(AbstractWidget.class)
public abstract class ClickableWidgetMixin {

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void phaze$cursorRequestHand(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        AbstractWidget self = (AbstractWidget) (Object) this;
        if (!self.visible) {
            return;
        }
        int x = self.getX();
        int y = self.getY();
        int w = self.getWidth();
        int h = self.getHeight();
        boolean over = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        if (!over) {
            return;
        }
        if (!self.active) {
            CursorManager.requestNotAllowed();
            return;
        }
        if (self instanceof EditBox) {
            CursorManager.requestBeam();
            return;
        }
        CursorManager.requestHand();
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"))
    private void phaze$cursorOnDrag(MouseButtonEvent event, double deltaX, double deltaY,
                                    CallbackInfoReturnable<Boolean> cir) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        AbstractWidget self = (AbstractWidget) (Object) this;
        if (self instanceof AbstractSliderButton) {
            return;
        }
        if (!phaze$looksLikeSlider(self)) {
            return;
        }
        CursorManager.notifyScroll(1.0, 0.0);
    }

    private static boolean phaze$looksLikeSlider(AbstractWidget w) {
        String n = w.getClass().getSimpleName();
        if (n == null || n.isEmpty()) {
            return false;
        }
        String lc = n.toLowerCase(java.util.Locale.ROOT);
        return lc.contains("slider")
                || lc.contains("range")
                || lc.contains("bar");
    }
}
