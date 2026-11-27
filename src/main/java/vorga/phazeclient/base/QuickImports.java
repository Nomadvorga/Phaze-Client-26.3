package vorga.phazeclient.base;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.Tesselator;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import vorga.phazeclient.api.system.draw.DrawEngineImpl;
import vorga.phazeclient.api.system.shape.implement.*;
import vorga.phazeclient.implement.menu.components.implement.window.WindowManager;

public interface QuickImports {
    DrawEngineImpl drawEngine = new DrawEngineImpl();
    Rectangle rectangle = new Rectangle();
    Arc arc = new Arc();
    InvertedArc invertedArc = new InvertedArc();
    InvertedRectangle invertedRectangle = new InvertedRectangle();
    Image image = new Image();
    WindowManager windowManager = WindowManager.INSTANCE;

    default Minecraft client() {
        return Minecraft.getInstance();
    }

    default Window getWindow() {
        Minecraft client = client();
        return client != null ? client.getWindow() : null;
    }

    default Window window() {
        return getWindow();
    }

    default DeltaTracker tickCounter() {
        Minecraft client = client();
        return client != null ? client.getDeltaTracker() : null;
    }

    default Tesselator tessellator() {
        return Tesselator.getInstance();
    }
}
