package vorga.phazeclient.mixins;

import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import vorga.phazeclient.base.util.input.KeyCodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.graphics.Animations;

@Mixin(MouseHandler.class)
public abstract class MouseCursorMixin {

    @Inject(method = "onScroll", at = @At("HEAD"), require = 1)
    private void phaze$cursorOnScroll(long window, double horizontal, double vertical, CallbackInfo ci) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gui.screen() == null) {
            return;
        }
        CursorManager.notifyScroll(horizontal, vertical);
    }

    @Inject(method = "onButton", at = @At("HEAD"))
    private void phaze$cursorOnMouseButton(long window, MouseButtonInfo rawButtonInfo, int rawAction, CallbackInfo ci) {
        int button = KeyCodes.fromMouseButton(rawButtonInfo.button());
        int action = KeyCodes.fromAction(rawAction);
        if (action == KeyCodes.RELEASE && button == KeyCodes.MOUSE_BUTTON_LEFT) {
            CursorManager.endDrag();
        }
    }
}
