package vorga.phazeclient.mixins.sodium;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.other.Animations;

/**
 * Hand cursor over Reese's Sodium Options buttons, tabs and option rows. Reese's 2.x draws these with its
 * own widgets; it used Sodium's, which the Sodium cursor mixins cover, before. Only loaded with Reese's.
 */
@Mixin(targets = {
        "me.flashyreese.mods.reeses_sodium_options.client.gui.widget.FlatButtonWidget",
        "me.flashyreese.mods.reeses_sodium_options.client.gui.frame.tab.TabButtonWidget",
        "me.flashyreese.mods.reeses_sodium_options.client.gui.frame.option.AbstractOptionRow"
}, remap = false)
public abstract class ReesesWidgetCursorMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0, remap = false)
    private void phaze$cursorRequestHand(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!Animations.getInstance().isDynamicCursorEnabled()) {
            return;
        }
        if (((GuiEventListener) (Object) this).isMouseOver(mouseX, mouseY)) {
            CursorManager.requestHand();
        }
    }
}
