package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;

/** Native HUD visibility is owned by Hud in26, rather than the old Options field. */
public final class HudNativeTestAccess {
    private HudNativeTestAccess() {}
    public static void setHudHidden(Minecraft client, boolean hidden) {
        if (client.gui.hud.isHidden() != hidden) client.gui.hud.toggle();
        if (client.gui.hud.isHidden() != hidden) throw new AssertionError("HUD visibility did not change");
    }
    public static int nativeLeft(Minecraft client) {
        return (org.lwjgl.sdl.SDLMouse.SDL_GetMouseState(null,null) & org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LMASK) != 0 ? 1 : 0;
    }
    public static void render(Minecraft client) {
        client.gameRenderer.extract(net.minecraft.client.DeltaTracker.ZERO, true);
        client.gameRenderer.render();
        com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().submit();
    }
    public static void awaitGpu() {
        var encoder = com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();
        try (var fence = encoder.createFence()) {
            encoder.submit();
            if (!fence.awaitCompletion(2_000_000_000L)) throw new AssertionError("Native GPU fence timed out");
        }
    }
    public static void flush(vorga.phazeclient.api.system.gfx.PhazeGraphics graphics) { graphics.flush(); }
}
