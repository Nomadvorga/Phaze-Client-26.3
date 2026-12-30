package vorga.phazeclient.mixins.test;

import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import vorga.phazeclient.base.util.input.KeyCodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.HudEditorInput;
import vorga.phazeclient.implement.hud.CustomHudRenderer;

/** Explicit -PhudEditorCallbacks for the complete suite or -PhudEditorOnly. Native input remains the default. */
public final class HudCallbackTestMixins {
    private HudCallbackTestMixins() {}

    @Mixin(MouseHandler.class)
    public abstract static class Buttons implements HudEditorInput.ButtonState {
        @Unique private boolean phazeTest$held;

        @Inject(method = "onButton(JLnet/minecraft/client/input/MouseButtonInfo;I)V", at = @At("HEAD"))
        private void phazeTest$observe(long window, MouseButtonInfo input, int action, CallbackInfo ci) {
            if (KeyCodes.fromMouseButton(input.button()) == KeyCodes.MOUSE_BUTTON_LEFT && window == Minecraft.getInstance().getWindow().handle()) {
                phazeTest$held = action == KeyCodes.PRESS;
            }
        }

        @Override
        public boolean phazeTest$leftDown() { return phazeTest$held; }
    }

    @Mixin(value = CustomHudRenderer.class, remap = false)
    public abstract static class Poll {
        // Fabric dispatches Minecraft callbacks without changing GLFW's physical button state.
        @Redirect(method = {"mousePressed", "sampleFrame"}, require = 3, allow = 3,
                at = @At(value = "INVOKE", target = "Lvorga/phazeclient/base/util/input/KeyCodes;isMouseDown(I)Z"))
        private static boolean phazeTest$button(int button) {
            Minecraft client = Minecraft.getInstance();
            if (button != KeyCodes.MOUSE_BUTTON_LEFT) {
                return KeyCodes.isMouseDown(button);
            }
            var state = (HudEditorInput.ButtonState) (Object) client.mouseHandler;
            return state.phazeTest$leftDown();
        }
    }
}
