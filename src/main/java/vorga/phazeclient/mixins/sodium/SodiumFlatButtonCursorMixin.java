package vorga.phazeclient.mixins.sodium;

import net.caffeinemc.mods.sodium.client.gui.widgets.FlatButtonWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.other.Animations;

/**
 * Hand cursor over Sodium's {@link FlatButtonWidget}s. Sodium's widgets do not extend vanilla's, so the
 * generic widget cursor mixin never sees them. Uses Sodium's own {@code isMouseOver}, the test it routes
 * clicks with. Only loaded with Sodium (see {@link vorga.phazeclient.mixins.PhazeMixinPlugin}).
 */
@Mixin(value = FlatButtonWidget.class, remap = false)
public abstract class SodiumFlatButtonCursorMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0, remap = false)
    private void phaze$cursorRequestHand(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!Animations.getInstance().isDynamicCursorEnabled()) {
            return;
        }
        FlatButtonWidget self = (FlatButtonWidget) (Object) this;
        if (self.isMouseOver(mouseX, mouseY)) {
            CursorManager.requestHand();
        }
    }
}
