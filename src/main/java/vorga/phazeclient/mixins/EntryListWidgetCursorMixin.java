package vorga.phazeclient.mixins;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.cursor.CursorManager;
import vorga.phazeclient.implement.features.modules.graphics.Animations;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;

@Mixin(AbstractSelectionList.class)
public abstract class EntryListWidgetCursorMixin {

    private static Field phaze$hoveredField = null;
    private static boolean phaze$lookupDone = false;

    @Inject(method = "extractWidgetRenderState", at = @At("TAIL"))
    private void phaze$cursorRequestHand(GuiGraphicsExtractor context, int mouseX, int mouseY, float delta, CallbackInfo ci) {
        if (!vorga.phazeclient.api.system.cursor.CursorManager.ownsCursor(net.minecraft.client.Minecraft.getInstance().gui.screen())) {
            return;
        }
        AbstractSelectionList<?> self = (AbstractSelectionList<?>) (Object) this;
        if (!self.isMouseOver(mouseX, mouseY)) {
            return;
        }
        Field f = phaze$resolveField();
        if (f == null) {
            return;
        }
        try {
            Object entry = f.get(self);
            if (entry == null) {
                return;
            }
            if (phaze$isIconOnlyScreen() && !phaze$pointerOverIconColumn(self, mouseX, mouseY)) {
                return;
            }
            CursorManager.requestHand();
        } catch (Throwable ignored) {
        }
    }

    private static boolean phaze$isIconOnlyScreen() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return false;
        }
        Screen s = mc.gui.screen();
        return s instanceof SelectWorldScreen || s instanceof JoinMultiplayerScreen;
    }

    private static boolean phaze$pointerOverIconColumn(AbstractSelectionList<?> self, double mouseX, double mouseY) {
        try {
            int left = self.getRowLeft();
            return mouseX >= left && mouseX < left + ICON_COLUMN_WIDTH;
        } catch (Throwable t) {
            return false;
        }
    }

    private static final int ICON_COLUMN_WIDTH = 32;

    private static Field phaze$resolveField() {
        if (phaze$lookupDone) {
            return phaze$hoveredField;
        }
        phaze$lookupDone = true;
        Class<?> cls = AbstractSelectionList.class;

        try {
            Field f = cls.getDeclaredField("hoveredEntry");
            f.setAccessible(true);
            phaze$hoveredField = f;
            return f;
        } catch (NoSuchFieldException ignored) {
        }

        try {
            for (Field f : cls.getDeclaredFields()) {
                int mods = f.getModifiers();
                if (Modifier.isStatic(mods) || Modifier.isFinal(mods)) {
                    continue;
                }
                Class<?> t = f.getType();
                if (t.getDeclaringClass() != cls) {
                    continue;
                }
                if (!Modifier.isAbstract(t.getModifiers())) {
                    continue;
                }
                f.setAccessible(true);
                phaze$hoveredField = f;
                return f;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }
}
