package vorga.phazeclient.mixins.iris;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.graphics.Animations;

@Mixin(targets = {
        "net.irisshaders.iris.gui.element.widget.BooleanElementWidget",
        "net.irisshaders.iris.gui.element.widget.SliderElementWidget",
        "net.irisshaders.iris.gui.element.widget.StringElementWidget",
        "net.irisshaders.iris.gui.element.widget.ProfileElementWidget",
        "net.irisshaders.iris.gui.element.widget.LinkElementWidget"
}, remap = false)
public abstract class IrisElementWidgetCursorMixin {

    @Inject(method = "render", at = @At("TAIL"), require = 0)
    private void phaze$cursorRequestHand(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta, boolean hovered, CallbackInfo ci) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        if (hovered) {
            CursorManager.requestHand();
        }
    }
}
