package vorga.phazeclient.mixins.sodium;

import net.caffeinemc.mods.sodium.client.gui.widgets.AbstractWidget;
import net.caffeinemc.mods.sodium.client.gui.widgets.CenteredFlatWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.other.Animations;

/**
 * Hand cursor over the page list of Sodium's options screen. Since Sodium 0.8 the page tabs are
 * {@link CenteredFlatWidget}s instead of flat buttons; headers in the same list are not selectable.
 */
@Mixin(value = CenteredFlatWidget.class, remap = false)
public abstract class SodiumCenteredFlatWidgetCursorMixin {
    @Shadow @Final private boolean isSelectable;
    @Shadow private boolean visible;

    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0, remap = false)
    private void phaze$cursorRequestHand(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!visible || !isSelectable || !Animations.getInstance().isDynamicCursorEnabled()) {
            return;
        }
        if (((AbstractWidget) (Object) this).isMouseOver(mouseX, mouseY)) {
            CursorManager.requestHand();
        }
    }
}
