package vorga.phazeclient.mixins.sodium;

import net.caffeinemc.mods.sodium.client.gui.widgets.FlatButtonWidget;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.graphics.Animations;

@Mixin(value = FlatButtonWidget.class, remap = false)
public abstract class SodiumFlatButtonCursorMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0, remap = false)
    private void phaze$cursorRequestHand(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        FlatButtonWidget self = (FlatButtonWidget) (Object) this;
        if (self.isMouseOver(mouseX, mouseY)) {
            CursorManager.requestHand();
        }
    }
}
