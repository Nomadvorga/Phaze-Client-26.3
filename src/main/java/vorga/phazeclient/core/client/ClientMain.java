package vorga.phazeclient.core.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.glfw.GLFW;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.MenuPanoramaRenderer;
import vorga.phazeclient.implement.menu.MenuPanoramaRegistry;
import vorga.phazeclient.implement.menu.UiMsdfIconAtlas;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.implement.features.modules.other.MotionBlur;
import vorga.phazeclient.implement.features.modules.other.ColorCorrection;

public class ClientMain implements ClientModInitializer {
    private static final KeyMapping OPEN_MENU_KEY = KeyBindingHelper.registerKeyBinding(
            new KeyMapping(
                    "key.phaze.open_menu",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_RIGHT_SHIFT,
                    "category.phaze"
            )
    );
    private static final KeyMapping GROUP_PING_KEY = KeyBindingHelper.registerKeyBinding(
            new KeyMapping(
                    "key.phaze.group_ping",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_G,
                    "category.phaze"
            )
    );

    private int preloadTimer = 0;
    private boolean guiPreloaded = false;
    private static final int PRELOAD_DELAY_TICKS = 40;

    @Override
    public void onInitializeClient() {
        MenuPanoramaRegistry.ensureDirectoryExists();
        vorga.phazeclient.implement.messenger.MessengerToasts.install();
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        ClientLifecycleEvents.CLIENT_STOPPING.register(this::onClientStopping);

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public void onResourceManagerReload(ResourceManager manager) {
                MotionBlur.getInstance().shader.reload();
                ColorCorrection.getInstance().shader.reload();
                MsdfFonts.onResourcesReloaded();
                UiMsdfIconAtlas.onResourcesReloaded();
                MenuPanoramaRenderer.onResourcesReloaded();
                MenuPanoramaRegistry.onResourcesReloaded();
                vorga.phazeclient.implement.features.modules.hud.PackDisplayHud.getInstance().onResourcesReloaded(Minecraft.getInstance());
                vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().invalidateNameWidths();
                ClientRenderResources.clear(Minecraft.getInstance());
            }

            @Override
            public Identifier getFabricId() {
                return Identifier.fromNamespaceAndPath("phazeclient", "shader_reloader");
            }
        });
    }

    private void onClientTick(Minecraft client) {

        while (OPEN_MENU_KEY.consumeClick()) {
            if (client.screen instanceof MenuScreen) {
                client.setScreen(null);
            } else {
                MenuScreen.INSTANCE.openGui();
            }
        }
        vorga.phazeclient.implement.messenger.ChatWorld.tick(client, GROUP_PING_KEY);

        if (!guiPreloaded) {
            preloadTimer++;
            if (preloadTimer >= PRELOAD_DELAY_TICKS) {
                MenuScreen.preload();
                guiPreloaded = true;
            }
        }

    }

    private void onClientStopping(Minecraft client) {
        ClientRenderResources.close(client);
        vorga.phazeclient.base.util.MessengerService.getInstance().stop();
        vorga.phazeclient.base.util.RemoteRulesService.getInstance().stop();
        vorga.phazeclient.core.Main.getInstance().getDiscordManager().stopRPC();
        vorga.phazeclient.implement.menu.loading.BootstrapLoadingRenderer.close();
    }
}
