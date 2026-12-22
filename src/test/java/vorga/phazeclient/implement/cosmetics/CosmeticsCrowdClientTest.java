package vorga.phazeclient.implement.cosmetics;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.implement.features.modules.client.Settings;
import vorga.phazeclient.implement.menu.MenuScreen;
import java.util.UUID;

public final class CosmeticsCrowdClientTest implements FabricClientGameTest {
    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(c -> c.gui.overlay() == null);
        context.getInput().resizeWindow(1280, 720);
        context.runOnClient(c -> {
            c.options.pauseOnLostFocus = false;
            c.options.renderDistance().set(3);
            c.options.improvedTransparency().set(true);
            c.options.guiScale().set(2);
            var entries = CosmeticsState.getInstance().getCatalog();
            if (entries.size() != CosmeticsCatalog.entries().size() || entries.size() != 239)
                throw new AssertionError("Unexpected cosmetics catalog size: " + entries.size());
            var legacy = new JsonObject();
            legacy.addProperty("Render Other Player Cosmetics", false);
            Settings.getInstance().migrateCosmeticVisibility(legacy);
            if (!legacy.get("Hide All Other Cosmetics").getAsBoolean()) throw new AssertionError("Visibility migration");
        });
        try (var world = context.worldBuilder().adjustSettings(w -> {
            w.setName("Cosmetics crowd");
            w.setSeed("849325");
            w.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            w.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            world.getConnection().waitForChunksRender();
            context.runOnClient(c -> {
                c.player.setYRot(0);
                c.player.setXRot(0);
                Settings.getInstance().hideAllOtherCosmetics.setValue(false);
                try {
                    var deadline = CosmeticsSyncService.class.getDeclaredField("nextQueryAllowedMs");
                    deadline.setAccessible(true);
                    deadline.setLong(CosmeticsSyncService.getInstance(), System.currentTimeMillis() + 60_000);
                } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
                for (int i = 0; i < 6; i++) {
                    UUID id = UUID.randomUUID();
                    var player = new RemotePlayer(c.level, new GameProfile(id, "Phaze" + i));
                    player.setId(900000 + i);
                    player.snapTo(c.player.getX() + (i % 3 - 1) * 2.5, c.player.getY(), c.player.getZ() + 4 + i / 3 * 3, 0, 0);
                    c.level.addEntity(player);
                    var event = new JsonObject();
                    event.addProperty("playerUuid", id.toString());
                    event.addProperty("cosmetic", "p2105201301401501601701801901a01b01c01d01");
                    event.addProperty("equipped", true);
                    event.addProperty("updatedAt", System.currentTimeMillis());
                    CosmeticsSyncService.getInstance().acceptEvent(event);
                }
            });
            context.waitTicks(55);
            long before = context.computeOnClient(c -> CosmeticsGpuRenderer.draws);
            context.waitTicks(4);
            System.out.println(context.takeScreenshot("cosmetics-crowd"));
            context.runOnClient(c -> {
                System.out.println("Cosmetic draws=" + CosmeticsGpuRenderer.draws + ", instances=" + CosmeticsGpuRenderer.instances
                        + ", transparent=" + CosmeticsGpuRenderer.transparentDraws);
                if (CosmeticsGpuRenderer.draws == before || CosmeticsGpuRenderer.instances <= CosmeticsGpuRenderer.draws)
                    throw new AssertionError("No instanced geometry");
                Settings.getInstance().hideAllOtherCosmetics.setValue(true);
            });
            context.waitTicks(5);
            long hidden = context.computeOnClient(c -> CosmeticsGpuRenderer.draws);
            context.waitTicks(5);
            context.runOnClient(c -> {
                if (hidden != CosmeticsGpuRenderer.draws) throw new AssertionError("Hidden players still draw cosmetics");
                Settings.getInstance().hideAllOtherCosmetics.setValue(false);
                MenuScreen.INSTANCE.openGui();
                MenuScreen.INSTANCE.openCosmeticsView();
            });
            context.waitTicks(45);
            System.out.println(context.takeScreenshot("cosmetics-page"));
            context.runOnClient(c -> c.gui.setScreen(null));
        }
    }
}
