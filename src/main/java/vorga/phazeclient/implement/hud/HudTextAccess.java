package vorga.phazeclient.implement.hud;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiTextRenderState;
import net.minecraft.util.FormattedCharSequence;

/** Resolve native private layout fields once, keeping queued text states immutable. */
final class HudTextAccess {
    static final VarHandle FONT = field("font", Font.class), TEXT = field("text", FormattedCharSequence.class);
    static final VarHandle X = field("x", int.class), Y = field("y", int.class), COLOR = field("color", int.class);
    static final VarHandle BACKGROUND = field("backgroundColor", int.class);
    static final VarHandle SHADOW = field("dropShadow", boolean.class), EMPTY = field("includeEmpty", boolean.class);
    static final VarHandle PREPARED = field("preparedText", Font.PreparedText.class);
    static final VarHandle BOUNDS = field("bounds", ScreenRectangle.class);
    private HudTextAccess() { }
    private static VarHandle field(String name, Class<?> type) {
        try {
            return MethodHandles.privateLookupIn(GuiTextRenderState.class, MethodHandles.lookup())
                    .findVarHandle(GuiTextRenderState.class, name, type);
        } catch (ReflectiveOperationException failure) { throw new ExceptionInInitializerError(failure); }
    }
}
