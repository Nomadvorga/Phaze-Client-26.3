package vorga.phazeclient.implement.menu;

/** Stable Phaze key codes at the version-specific screen boundary. */
public record MenuKey(int key, int scancode, int modifiers) {
    public int nativeModifiers() {
        int result = 0;
        if ((modifiers & 1) != 0) result |= com.mojang.blaze3d.platform.InputConstants.MOD_SHIFT;
        if ((modifiers & 2) != 0) result |= com.mojang.blaze3d.platform.InputConstants.MOD_CONTROL;
        if ((modifiers & 4) != 0) result |= com.mojang.blaze3d.platform.InputConstants.MOD_ALT;
        if ((modifiers & 8) != 0) result |= com.mojang.blaze3d.platform.InputConstants.MOD_SUPER;
        if ((modifiers & 16) != 0) result |= com.mojang.blaze3d.platform.InputConstants.MOD_CAPS_LOCK;
        if ((modifiers & 32) != 0) result |= com.mojang.blaze3d.platform.InputConstants.MOD_NUM_LOCK;
        return result;
    }
    public boolean hasCtrlOrCmd() { return (modifiers & (2 | 8)) != 0; }
    public boolean hasShift() { return (modifiers & 1) != 0; }
    public boolean hasAlt() { return (modifiers & 4) != 0; }
}
