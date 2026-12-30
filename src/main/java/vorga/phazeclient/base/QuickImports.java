package vorga.phazeclient.base;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.DeltaTracker;
import vorga.phazeclient.api.system.draw.DrawEngineImpl;
import vorga.phazeclient.api.system.shape.implement.*;

public interface QuickImports {
    DrawEngineImpl drawEngine = new DrawEngineImpl();
    Rectangle rectangle = new Rectangle();
    Arc arc = new Arc();
    InvertedArc invertedArc = new InvertedArc();
    InvertedRectangle invertedRectangle = new InvertedRectangle();
    Image image = new Image();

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

}
