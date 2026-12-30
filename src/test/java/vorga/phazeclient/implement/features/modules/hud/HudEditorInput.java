package vorga.phazeclient.implement.features.modules.hud;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The default suite always uses the native window. Callback input is a separate, opt-in run. */
public interface HudEditorInput extends AutoCloseable {
    void hold(ClientGameTestContext context);
    void release(ClientGameTestContext context);
    @Override void close();

    interface ButtonState {
        boolean phazeTest$leftDown();
    }

    final class Callbacks implements HudEditorInput {
        private ClientGameTestContext pending;

        @Override
        public void hold(ClientGameTestContext context) {
            if (pending != null) throw new AssertionError("Previous callback press was not released");
            pending = context;
            context.getInput().holdMouse(InputConstants.MOUSE_BUTTON_LEFT);
            await(context, true);
        }

        @Override
        public void release(ClientGameTestContext context) {
            if (pending != context) throw new AssertionError("No callback press in this test");
            context.getInput().releaseMouse(InputConstants.MOUSE_BUTTON_LEFT);
            pending = null;
            await(context, false);
        }

        private static void await(ClientGameTestContext context, boolean expected) {
            context.waitFor(client -> ((ButtonState) (Object) client.mouseHandler).phazeTest$leftDown() == expected);
        }

        @Override
        public void close() {
            if (pending != null) release(pending);
        }
    }
}
