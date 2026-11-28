package vorga.phazeclient.base.util.input;

import net.minecraft.client.input.InputQuirks;
import com.mojang.blaze3d.platform.InputConstants;
import org.lwjgl.sdl.SDLMouse;

import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * The client's own key ids: keyboard keys from 32 up, mouse buttons 0..7 and -1 for none.
 *
 * <p>These are the values configs have always stored, so saved binds stay valid. Minecraft's own
 * input uses SDL scancodes, 1-based mouse buttons and different modifier and action values; every
 * value crossing between the two goes through the conversions below.</p>
 */
public final class KeyCodes {
    public static final int KEY_UNKNOWN = -1;

    public static final int KEY_SPACE = 32;
    public static final int KEY_APOSTROPHE = 39;
    public static final int KEY_COMMA = 44;
    public static final int KEY_MINUS = 45;
    public static final int KEY_PERIOD = 46;
    public static final int KEY_SLASH = 47;
    public static final int KEY_0 = 48;
    public static final int KEY_1 = 49;
    public static final int KEY_2 = 50;
    public static final int KEY_3 = 51;
    public static final int KEY_4 = 52;
    public static final int KEY_5 = 53;
    public static final int KEY_6 = 54;
    public static final int KEY_7 = 55;
    public static final int KEY_8 = 56;
    public static final int KEY_9 = 57;
    public static final int KEY_SEMICOLON = 59;
    public static final int KEY_EQUAL = 61;
    public static final int KEY_A = 65;
    public static final int KEY_B = 66;
    public static final int KEY_C = 67;
    public static final int KEY_D = 68;
    public static final int KEY_E = 69;
    public static final int KEY_F = 70;
    public static final int KEY_G = 71;
    public static final int KEY_H = 72;
    public static final int KEY_I = 73;
    public static final int KEY_J = 74;
    public static final int KEY_K = 75;
    public static final int KEY_L = 76;
    public static final int KEY_M = 77;
    public static final int KEY_N = 78;
    public static final int KEY_O = 79;
    public static final int KEY_P = 80;
    public static final int KEY_Q = 81;
    public static final int KEY_R = 82;
    public static final int KEY_S = 83;
    public static final int KEY_T = 84;
    public static final int KEY_U = 85;
    public static final int KEY_V = 86;
    public static final int KEY_W = 87;
    public static final int KEY_X = 88;
    public static final int KEY_Y = 89;
    public static final int KEY_Z = 90;
    public static final int KEY_LEFT_BRACKET = 91;
    public static final int KEY_BACKSLASH = 92;
    public static final int KEY_RIGHT_BRACKET = 93;
    public static final int KEY_GRAVE_ACCENT = 96;
    public static final int KEY_WORLD_1 = 161;
    public static final int KEY_WORLD_2 = 162;
    public static final int KEY_ESCAPE = 256;
    public static final int KEY_ENTER = 257;
    public static final int KEY_TAB = 258;
    public static final int KEY_BACKSPACE = 259;
    public static final int KEY_INSERT = 260;
    public static final int KEY_DELETE = 261;
    public static final int KEY_RIGHT = 262;
    public static final int KEY_LEFT = 263;
    public static final int KEY_DOWN = 264;
    public static final int KEY_UP = 265;
    public static final int KEY_PAGE_UP = 266;
    public static final int KEY_PAGE_DOWN = 267;
    public static final int KEY_HOME = 268;
    public static final int KEY_END = 269;
    public static final int KEY_CAPS_LOCK = 280;
    public static final int KEY_SCROLL_LOCK = 281;
    public static final int KEY_NUM_LOCK = 282;
    public static final int KEY_PRINT_SCREEN = 283;
    public static final int KEY_PAUSE = 284;
    public static final int KEY_F1 = 290;
    public static final int KEY_F2 = 291;
    public static final int KEY_F3 = 292;
    public static final int KEY_F4 = 293;
    public static final int KEY_F5 = 294;
    public static final int KEY_F6 = 295;
    public static final int KEY_F7 = 296;
    public static final int KEY_F8 = 297;
    public static final int KEY_F9 = 298;
    public static final int KEY_F10 = 299;
    public static final int KEY_F11 = 300;
    public static final int KEY_F12 = 301;
    public static final int KEY_F13 = 302;
    public static final int KEY_F14 = 303;
    public static final int KEY_F15 = 304;
    public static final int KEY_F16 = 305;
    public static final int KEY_F17 = 306;
    public static final int KEY_F18 = 307;
    public static final int KEY_F19 = 308;
    public static final int KEY_F20 = 309;
    public static final int KEY_F21 = 310;
    public static final int KEY_F22 = 311;
    public static final int KEY_F23 = 312;
    public static final int KEY_F24 = 313;
    /** No scancode exists for it, so it can be stored but never fires. */
    public static final int KEY_F25 = 314;
    public static final int KEY_KP_0 = 320;
    public static final int KEY_KP_1 = 321;
    public static final int KEY_KP_2 = 322;
    public static final int KEY_KP_3 = 323;
    public static final int KEY_KP_4 = 324;
    public static final int KEY_KP_5 = 325;
    public static final int KEY_KP_6 = 326;
    public static final int KEY_KP_7 = 327;
    public static final int KEY_KP_8 = 328;
    public static final int KEY_KP_9 = 329;
    public static final int KEY_KP_DECIMAL = 330;
    public static final int KEY_KP_DIVIDE = 331;
    public static final int KEY_KP_MULTIPLY = 332;
    public static final int KEY_KP_SUBTRACT = 333;
    public static final int KEY_KP_ADD = 334;
    public static final int KEY_KP_ENTER = 335;
    public static final int KEY_KP_EQUAL = 336;
    public static final int KEY_LEFT_SHIFT = 340;
    public static final int KEY_LEFT_CONTROL = 341;
    public static final int KEY_LEFT_ALT = 342;
    public static final int KEY_LEFT_SUPER = 343;
    public static final int KEY_RIGHT_SHIFT = 344;
    public static final int KEY_RIGHT_CONTROL = 345;
    public static final int KEY_RIGHT_ALT = 346;
    public static final int KEY_RIGHT_SUPER = 347;
    public static final int KEY_MENU = 348;
    public static final int KEY_LAST = KEY_MENU;

    public static final int MOUSE_BUTTON_LEFT = 0;
    public static final int MOUSE_BUTTON_RIGHT = 1;
    public static final int MOUSE_BUTTON_MIDDLE = 2;
    public static final int MOUSE_BUTTON_4 = 3;
    public static final int MOUSE_BUTTON_5 = 4;
    public static final int MOUSE_BUTTON_6 = 5;
    public static final int MOUSE_BUTTON_7 = 6;
    public static final int MOUSE_BUTTON_8 = 7;
    public static final int MOUSE_BUTTON_LAST = MOUSE_BUTTON_8;

    public static final int RELEASE = 0;
    public static final int PRESS = 1;
    public static final int REPEAT = 2;

    public static final int MOD_SHIFT = 0x1;
    public static final int MOD_CONTROL = 0x2;
    public static final int MOD_ALT = 0x4;
    public static final int MOD_SUPER = 0x8;
    public static final int MOD_CAPS_LOCK = 0x10;
    public static final int MOD_NUM_LOCK = 0x20;

    private static final int SCANCODE_COUNT = 256;
    private static final int[] SCANCODE_TO_KEY = new int[SCANCODE_COUNT];
    private static final int[] KEY_TO_SCANCODE = new int[KEY_LAST + 1];

    static {
        Arrays.fill(SCANCODE_TO_KEY, KEY_UNKNOWN);
        for (int i = 0; i < 26; i++) pair(KEY_A + i, InputConstants.KEY_A + i);
        for (int i = 0; i < 9; i++) pair(KEY_1 + i, InputConstants.KEY_1 + i);
        pair(KEY_0, InputConstants.KEY_0);
        for (int i = 0; i < 12; i++) pair(KEY_F1 + i, InputConstants.KEY_F1 + i);
        for (int i = 0; i < 12; i++) pair(KEY_F13 + i, InputConstants.KEY_F13 + i);
        for (int i = 0; i < 9; i++) pair(KEY_KP_1 + i, InputConstants.KEY_NUMPAD1 + i);
        pair(KEY_KP_0, InputConstants.KEY_NUMPAD0);
        pair(KEY_SPACE, InputConstants.KEY_SPACE);
        pair(KEY_APOSTROPHE, InputConstants.KEY_APOSTROPHE);
        pair(KEY_COMMA, InputConstants.KEY_COMMA);
        pair(KEY_MINUS, InputConstants.KEY_MINUS);
        pair(KEY_PERIOD, InputConstants.KEY_PERIOD);
        pair(KEY_SLASH, InputConstants.KEY_SLASH);
        pair(KEY_SEMICOLON, InputConstants.KEY_SEMICOLON);
        pair(KEY_EQUAL, InputConstants.KEY_EQUALS);
        pair(KEY_LEFT_BRACKET, InputConstants.KEY_LBRACKET);
        pair(KEY_BACKSLASH, InputConstants.KEY_BACKSLASH);
        pair(KEY_RIGHT_BRACKET, InputConstants.KEY_RBRACKET);
        pair(KEY_GRAVE_ACCENT, InputConstants.KEY_GRAVE);
        pair(KEY_WORLD_1, 50);
        pair(KEY_WORLD_2, 100);
        pair(KEY_ESCAPE, InputConstants.KEY_ESCAPE);
        pair(KEY_ENTER, InputConstants.KEY_RETURN);
        pair(KEY_TAB, InputConstants.KEY_TAB);
        pair(KEY_BACKSPACE, InputConstants.KEY_BACKSPACE);
        pair(KEY_INSERT, InputConstants.KEY_INSERT);
        pair(KEY_DELETE, InputConstants.KEY_DELETE);
        pair(KEY_RIGHT, InputConstants.KEY_RIGHT);
        pair(KEY_LEFT, InputConstants.KEY_LEFT);
        pair(KEY_DOWN, InputConstants.KEY_DOWN);
        pair(KEY_UP, InputConstants.KEY_UP);
        pair(KEY_PAGE_UP, InputConstants.KEY_PAGEUP);
        pair(KEY_PAGE_DOWN, InputConstants.KEY_PAGEDOWN);
        pair(KEY_HOME, InputConstants.KEY_HOME);
        pair(KEY_END, InputConstants.KEY_END);
        pair(KEY_CAPS_LOCK, InputConstants.KEY_CAPSLOCK);
        pair(KEY_SCROLL_LOCK, InputConstants.KEY_SCROLLLOCK);
        pair(KEY_NUM_LOCK, InputConstants.KEY_NUMLOCK);
        pair(KEY_PRINT_SCREEN, InputConstants.KEY_PRINTSCREEN);
        pair(KEY_PAUSE, InputConstants.KEY_PAUSE);
        pair(KEY_KP_DECIMAL, 99);
        pair(KEY_KP_DIVIDE, 84);
        pair(KEY_KP_MULTIPLY, InputConstants.KEY_MULTIPLY);
        pair(KEY_KP_SUBTRACT, 86);
        pair(KEY_KP_ADD, InputConstants.KEY_ADD);
        pair(KEY_KP_ENTER, InputConstants.KEY_NUMPADENTER);
        pair(KEY_KP_EQUAL, InputConstants.KEY_NUMPADEQUALS);
        pair(KEY_LEFT_SHIFT, InputConstants.KEY_LSHIFT);
        pair(KEY_LEFT_CONTROL, InputConstants.KEY_LCONTROL);
        pair(KEY_LEFT_ALT, InputConstants.KEY_LALT);
        pair(KEY_LEFT_SUPER, InputConstants.KEY_LGUI);
        pair(KEY_RIGHT_SHIFT, InputConstants.KEY_RSHIFT);
        pair(KEY_RIGHT_CONTROL, InputConstants.KEY_RCONTROL);
        pair(KEY_RIGHT_ALT, InputConstants.KEY_RALT);
        pair(KEY_RIGHT_SUPER, InputConstants.KEY_RGUI);
        pair(KEY_MENU, 101);
    }

    private KeyCodes() {
    }

    private static void pair(int key, int scancode) {
        SCANCODE_TO_KEY[scancode] = key;
        KEY_TO_SCANCODE[key] = scancode;
    }

    /** Key id for the scancode Minecraft reports ({@code KeyEvent.key()}), or {@link #KEY_UNKNOWN}. */
    public static int fromScancode(int scancode) {
        return scancode >= 0 && scancode < SCANCODE_COUNT ? SCANCODE_TO_KEY[scancode] : KEY_UNKNOWN;
    }

    /** Scancode for a key id, or 0 (Minecraft's unknown key) when there is none. */
    public static int toScancode(int key) {
        return key >= 0 && key <= KEY_LAST ? KEY_TO_SCANCODE[key] : 0;
    }

    /** Mouse button id for the 1-based button Minecraft reports (left, middle, right, extras). */
    public static int fromMouseButton(int button) {
        return switch (button) {
            case InputConstants.MOUSE_BUTTON_LEFT -> MOUSE_BUTTON_LEFT;
            case InputConstants.MOUSE_BUTTON_MIDDLE -> MOUSE_BUTTON_MIDDLE;
            case InputConstants.MOUSE_BUTTON_RIGHT -> MOUSE_BUTTON_RIGHT;
            default -> button - 1;
        };
    }

    public static int toMouseButton(int button) {
        return switch (button) {
            case MOUSE_BUTTON_LEFT -> InputConstants.MOUSE_BUTTON_LEFT;
            case MOUSE_BUTTON_MIDDLE -> InputConstants.MOUSE_BUTTON_MIDDLE;
            case MOUSE_BUTTON_RIGHT -> InputConstants.MOUSE_BUTTON_RIGHT;
            default -> button + 1;
        };
    }

    public static int fromAction(int action) {
        return action == InputConstants.REPEAT ? REPEAT : action;
    }

    public static int fromModifiers(int modifiers) {
        int result = 0;
        if ((modifiers & InputConstants.MOD_SHIFT) != 0) result |= MOD_SHIFT;
        if ((modifiers & InputConstants.MOD_CONTROL) != 0) result |= MOD_CONTROL;
        if ((modifiers & InputConstants.MOD_ALT) != 0) result |= MOD_ALT;
        if ((modifiers & InputConstants.MOD_SUPER) != 0) result |= MOD_SUPER;
        if ((modifiers & InputConstants.MOD_CAPS_LOCK) != 0) result |= MOD_CAPS_LOCK;
        if ((modifiers & InputConstants.MOD_NUM_LOCK) != 0) result |= MOD_NUM_LOCK;
        return result;
    }

    public static boolean hasShiftDown() {
        return isKeyDown(KEY_LEFT_SHIFT) || isKeyDown(KEY_RIGHT_SHIFT);
    }

    /** The editing shortcut modifier: Command on macOS, Control elsewhere. */
    public static boolean hasControlDown() {
        return InputQuirks.REPLACE_CTRL_KEY_WITH_CMD_KEY
                ? isKeyDown(KEY_LEFT_SUPER) || isKeyDown(KEY_RIGHT_SUPER)
                : isKeyDown(KEY_LEFT_CONTROL) || isKeyDown(KEY_RIGHT_CONTROL);
    }

    public static boolean isKeyDown(int key) {
        int scancode = toScancode(key);
        return scancode != 0 && InputConstants.isKeyDown(scancode);
    }

    public static boolean isMouseDown(int button) {
        if (button < 0 || button > MOUSE_BUTTON_LAST) return false;
        int state = SDLMouse.SDL_GetMouseState((FloatBuffer) null, (FloatBuffer) null);
        return (state & (1 << (toMouseButton(button) - 1))) != 0;
    }
}
