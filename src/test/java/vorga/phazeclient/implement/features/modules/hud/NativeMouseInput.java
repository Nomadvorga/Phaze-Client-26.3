package vorga.phazeclient.implement.features.modules.hud;

import com.sun.jna.Native;
import com.sun.jna.Platform;
import com.sun.jna.Pointer;
import com.sun.jna.win32.StdCallLibrary;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import org.lwjgl.sdl.SDLVideo;
import org.lwjgl.sdl.SDLProperties;
import org.lwjgl.sdl.SDLEvents;
import vorga.phazeclient.base.util.input.KeyCodes;

/** Fabric's callbacks do not change SDL's native button state; use this window's Win32 queue. */
final class NativeMouseInput implements AutoCloseable {
    private final WindowsMouse mouse;
    private Pointer targetWindow;
    private ClientGameTestContext activeContext;

    NativeMouseInput() {
        if (!Platform.isWindows()) throw new AssertionError("Native HUD mouse verification needs a Windows desktop");
        mouse = Native.load("user32", WindowsMouse.class);
    }

    void hold(ClientGameTestContext context) {
        activeContext = context;
        context.getInput().holdMouse(org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT);
        context.runOnClient(client -> {
            long window = client.getWindow().handle();
            targetWindow = new Pointer(SDLProperties.SDL_GetPointerProperty(SDLVideo.SDL_GetWindowProperties(window), SDLVideo.SDL_PROP_WINDOW_WIN32_HWND_POINTER, 0L));
            if (Pointer.nativeValue(targetWindow) == 0) throw new AssertionError("SDL window has no HWND");
            postButton(1);
        });
        awaitButton(context, 1);
    }

    void release(ClientGameTestContext context) {
        context.runOnClient(client -> postButton(0));
        context.getInput().releaseMouse(org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LEFT);
        awaitButton(context, 0);
        activeContext = null;
    }

    private void postButton(int action) {
        // Dispatch through the real SDL Win32 backend, never its private state
        // or a global desktop click that could reach an installed client.
        int message = action == 1 ? 0x0201 : 0x0202;
        Pointer buttons = action == 1 ? new Pointer(1) : Pointer.NULL;
        if (!mouse.PostMessageW(targetWindow, message, buttons, new Pointer(24 | (24 << 16)))) {
            throw new AssertionError("Could not post a mouse event to the test HWND: " + Native.getLastError());
        }
    }

    private void awaitButton(ClientGameTestContext context, int expected) {
        try {
            context.waitFor(client -> {
                SDLEvents.SDL_PumpEvents();
                return KeyCodes.isMouseDown(0) == (expected == 1);
            });
        } catch (AssertionError failure) {
            throw inputFailure(context, expected == 1 ? "press" : "release", failure);
        }
    }

    private AssertionError inputFailure(ClientGameTestContext context, String action, AssertionError cause) {
        String state = context.computeOnClient(client -> {
            return "target=" + targetWindow + ", foreground=" + mouse.GetForegroundWindow()
                    + ", sdlFocus=" + client.isWindowActive()
                    + ", sdlButton=" + KeyCodes.isMouseDown(0)
                    + ", hudPointer=" + client.mouseHandler.xpos() + "," + client.mouseHandler.ypos();
        });
        return new AssertionError("Native test-window mouse " + action + " was not delivered: " + state, cause);
    }

    @Override
    public void close() {
        if (activeContext != null) release(activeContext);
    }

    public interface WindowsMouse extends StdCallLibrary {
        Pointer GetForegroundWindow();
        boolean PostMessageW(Pointer window, int message, Pointer wParam, Pointer lParam);
    }
}
