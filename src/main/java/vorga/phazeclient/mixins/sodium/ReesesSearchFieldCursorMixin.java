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
 * I-beam cursor over the Reese's Sodium Options search field, which is Reese's own text field and not a
 * vanilla {@code EditBox}. Only loaded with Reese's (see {@link vorga.phazeclient.mixins.PhazeMixinPlugin}).
 */
@Mixin(targets = "me.flashyreese.mods.reeses_sodium_options.client.gui.widget.TextFieldWidget", remap = false)
public abstract class ReesesSearchFieldCursorMixin {
    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0, remap = false)
    private void phaze$cursorRequestBeam(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!Animations.getInstance().isDynamicCursorEnabled()) {
            return;
        }
        if (((GuiEventListener) (Object) this).isMouseOver(mouseX, mouseY)) {
            CursorManager.requestBeam();
        }
    }
}
