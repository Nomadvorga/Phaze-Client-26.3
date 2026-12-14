package vorga.phazeclient.core.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry;
import vorga.phazeclient.implement.cosmetics.CosmeticsPreviewPicture;
import vorga.phazeclient.implement.features.modules.hud.ComboCounterHud;
import vorga.phazeclient.implement.hud.PaperDollPicture;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.MenuPanoramaRenderer;
import vorga.phazeclient.implement.menu.MenuPanoramaRegistry;
import vorga.phazeclient.implement.menu.UiMsdfIconAtlas;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.implement.features.modules.other.MotionBlur;
import vorga.phazeclient.implement.features.modules.other.ColorCorrection;

public class ClientMain implements ClientModInitializer {
    private static final KeyMapping.Category KEY_CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("phaze", "general"));
    private static final KeyMapping OPEN_MENU_KEY = KeyMappingHelper.registerKeyMapping(
            new KeyMapping(
                    "key.phaze.open_menu",
                    InputConstants.Type.KEYBOARD,
                    KeyCodes.toScancode(KeyCodes.KEY_RIGHT_SHIFT),
                    KEY_CATEGORY
            )
    );
    private static final KeyMapping GROUP_PING_KEY = KeyMappingHelper.registerKeyMapping(
            new KeyMapping(
                    "key.phaze.group_ping",
                    InputConstants.Type.KEYBOARD,
                    KeyCodes.toScancode(KeyCodes.KEY_G),
                    KEY_CATEGORY
            )
    );

    @Override
    public void onInitializeClient() {
        MenuPanoramaRegistry.ensureDirectoryExists();
        vorga.phazeclient.implement.messenger.MessengerToasts.install();
        vorga.phazeclient.implement.update.UpdateService.checkAsync();
        ClientTickEvents.END_CLIENT_TICK.register(this::onClientTick);
        PictureInPictureRendererRegistry.register(context -> new PaperDollPicture.Renderer(context.minecraft()));
        PictureInPictureRendererRegistry.register(context -> new CosmeticsPreviewPicture.Renderer(context.minecraft()));
        ClientLifecycleEvents.CLIENT_STOPPING.register(this::onClientStopping);

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public void onResourceManagerReload(ResourceManager manager) {
                MotionBlur.getInstance().shader.reload();
                ColorCorrection.getInstance().shader.reload();
                MsdfFonts.onResourcesReloaded();
                UiMsdfIconAtlas.onResourcesReloaded();
                MenuPanoramaRenderer.onResourcesReloaded();
                // External ZIP panoramas keep their dynamic textures across resource-pack reloads.
                vorga.phazeclient.implement.features.modules.hud.PackDisplayHud.getInstance().onResourcesReloaded(Minecraft.getInstance());
                vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().invalidateNameWidths();
                ClientRenderResources.clear(Minecraft.getInstance());
                vorga.phazeclient.implement.features.modules.other.ChunkAnimator.getInstance().onResourcesReloaded(manager);
            }

            @Override
            public Identifier getFabricId() {
                return Identifier.fromNamespaceAndPath("phazeclient", "shader_reloader");
            }
        });
    }

    private void onClientTick(Minecraft client) {
        // Keep expiring the HUD state while disconnected, even when no HUD is drawn.
        ComboCounterHud.getInstance().expireIfIdle();

        while (OPEN_MENU_KEY.consumeClick()) {
            if (client.gui.screen() instanceof MenuScreen) {
                client.gui.setScreen(null);
            } else {
                MenuScreen.INSTANCE.openGui();
            }
        }
        vorga.phazeclient.implement.messenger.ChatWorld.tick(client, GROUP_PING_KEY);
    }

    private void onClientStopping(Minecraft client) {
        vorga.phazeclient.implement.cosmetics.CosmeticsRenderer.releaseRenderBuffers();
        vorga.phazeclient.implement.menu.MenuPanoramaRegistry.close(client);
        ClientRenderResources.close(client);
        vorga.phazeclient.base.util.MessengerService.getInstance().stop();
        vorga.phazeclient.base.util.RemoteRulesService.getInstance().stop();
        vorga.phazeclient.core.Main.getInstance().getDiscordManager().stopRPC();
        vorga.phazeclient.implement.menu.loading.BootstrapLoadingRenderer.close();
    }
}
