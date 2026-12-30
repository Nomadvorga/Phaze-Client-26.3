package vorga.phazeclient.implement.menu.components.implement.other;

import net.minecraft.client.Minecraft;
import vorga.phazeclient.base.util.input.KeyCodes;

/** Client keyboard boundary shared by the composer and the smaller text fields. */
final class MessengerKeyboard {
    private MessengerKeyboard() {}

    static boolean shiftDown() {
        long handle = Minecraft.getInstance().getWindow().handle();
        return KeyCodes.isKeyDown(KeyCodes.KEY_LEFT_SHIFT)
                || KeyCodes.isKeyDown(KeyCodes.KEY_RIGHT_SHIFT);
    }

    static String paste() {
        return Minecraft.getInstance().keyboardHandler.getClipboard();
    }

    static void copy(String value) {
        Minecraft.getInstance().keyboardHandler.setClipboard(value);
    }
}
