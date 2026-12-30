package vorga.phazeclient.core.client;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.resources.Identifier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import vorga.phazeclient.base.util.input.KeyCodes;
import vorga.phazeclient.api.feature.module.ModuleProvider;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.core.ReloadSteps;
import vorga.phazeclient.core.ShutdownSteps;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.implement.menu.MenuPanoramaRenderer;
import vorga.phazeclient.implement.menu.MenuPanoramaRegistry;
import vorga.phazeclient.implement.menu.UiMsdfIconAtlas;
import vorga.phazeclient.api.system.font.msdf.MsdfFonts;
import vorga.phazeclient.implement.features.modules.graphics.MotionBlur;
import vorga.phazeclient.implement.features.modules.graphics.ColorCorrection;

public class ClientMain implements ClientModInitializer {
    private KeyMapping openMenuKey;
    private KeyMapping groupPingKey;

    @Override
    public void onInitializeClient() {
        Main main = Main.getInstance();
        main.initializeClient(() -> initialize(main));
    }

    private void initialize(Main main) {
        ModuleProvider modules = main.getModuleProvider();
        main.registerClientCleanup(() -> closeResources(modules));
        var category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("phaze", "phaze"));
        openMenuKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.phaze.open_menu", InputConstants.Type.KEYBOARD, KeyCodes.toScancode(KeyCodes.KEY_RIGHT_SHIFT), category));
        groupPingKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.phaze.group_ping", InputConstants.Type.KEYBOARD, KeyCodes.toScancode(KeyCodes.KEY_G), category));
        MenuPanoramaRegistry.reload();
        vorga.phazeclient.implement.update.UpdateService.checkAsync();
        vorga.phazeclient.implement.messenger.MessengerToasts.install();
        // CosmeticPreviewRegistrationMixin installs the native catalog and cached player renderers.
        PictureInPictureRendererRegistry.register(context ->
                new vorga.phazeclient.implement.hud.PaperDollPicture.Renderer(context.minecraft()));
        vorga.phazeclient.implement.hud.CustomHudRenderer.initializePanels(modules.getModules());
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (main.isActive()) onClientTick(client, modules);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            if (main.isActive()) ClientRenderResources.disconnect(client);
        });
        // Preserve the depth seen by vanilla labels before accessories write to the world target.
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.END_MAIN.register(
                context -> {
                    if (main.isActive()) vorga.phazeclient.api.system.render.WorldOverlayRenderer.captureLabelDepth();
                });
        net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.END_MAIN.register(
                context -> {
                    if (main.isActive()) vorga.phazeclient.implement.cosmetics.CosmeticsRenderer.drawLateWorldCosmetics();
                });

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(new SimpleSynchronousResourceReloadListener() {
            @Override
            public void onResourceManagerReload(ResourceManager manager) {
                if (!main.isActive()) return;
                // Resolve singletons inside each step so initialization failures are isolated too.
                ReloadSteps.run(
                        () -> vorga.phazeclient.base.util.ClientItemNames.reload(manager),
                        () -> MotionBlur.getInstance().shader.reload(),
                        () -> ColorCorrection.getInstance().shader.reload(),
                        MsdfFonts::onResourcesReloaded,
                        vorga.phazeclient.implement.menu.MenuFrameCache::onResourcesReloaded,
                        UiMsdfIconAtlas::onResourcesReloaded,
                        MenuPanoramaRenderer::onResourcesReloaded,
                        vorga.phazeclient.implement.hud.HudTextDraw::invalidateWidths,
                        () -> vorga.phazeclient.implement.features.modules.hud.PackDisplayHud.getInstance().onResourcesReloaded(Minecraft.getInstance()),
                        () -> vorga.phazeclient.implement.features.modules.hud.BossBarHud.getInstance().invalidateNameWidths(),
                        () -> ClientRenderResources.clear(Minecraft.getInstance()),
                        () -> vorga.phazeclient.implement.features.modules.world.ChunkAnimator.getInstance().onResourcesReloaded(manager)
                );
            }

            @Override
            public Identifier getFabricId() {
                return Identifier.fromNamespaceAndPath("phazeclient", "shader_reloader");
            }
        });
    }

    private void onClientTick(Minecraft client, ModuleProvider modules) {
        if (!client.isWindowActive()) {
            modules.releaseInputs();
        }
        vorga.phazeclient.implement.hud.CustomHudRenderer.tickPanels(client);
        vorga.phazeclient.implement.features.modules.hud.ComboCounterHud.getInstance().expireIfIdle();
        vorga.phazeclient.implement.cosmetics.CosmeticsSyncService.getInstance().tick(client);
        while (openMenuKey.consumeClick()) {
            if (client.gui.screen() instanceof MenuScreen) {
                client.gui.setScreen(null);
            } else {
                MenuScreen.INSTANCE.openGui();
            }
        }
        vorga.phazeclient.implement.messenger.ChatWorld.tick(client, groupPingKey);

    }

    private static void closeResources(ModuleProvider modules) {
        ShutdownSteps.run("updates", () -> vorga.phazeclient.implement.update.UpdateService.getInstance().stop());
        ShutdownSteps.run("pack previews", () -> vorga.phazeclient.implement.features.modules.packs.PackPreviewRenderer.shutdown());
        ShutdownSteps.run("statistics", () -> {
            for (var module : modules.getModules()) {
                if (module instanceof vorga.phazeclient.implement.features.modules.hud.PvpStatsHud panel)
                    ShutdownSteps.run(panel.getIdentifier(), panel::saveHistory);
            }
        });
        ShutdownSteps.run("render resources", () -> ClientRenderResources.close(Minecraft.getInstance()));
        ShutdownSteps.run("loading screen", () -> vorga.phazeclient.implement.menu.loading.BootstrapLoadingRenderer.close());
    }
}
