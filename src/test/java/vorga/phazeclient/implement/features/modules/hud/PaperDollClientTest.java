package vorga.phazeclient.implement.features.modules.hud;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vorga.phazeclient.api.system.hud.HudPixels;
import vorga.phazeclient.implement.features.modules.other.HudOptimizer;
import vorga.phazeclient.implement.hud.PaperDollRenderer;

import java.util.Arrays;
import java.util.Locale;

public final class PaperDollClientTest implements FabricClientGameTest {
    private static final int ROUNDS = 10;
    private static final int FRAMES = 60;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(client -> {
            client.options.pauseOnLostFocus = false;
            if (client.gui.hud.isHidden()) client.gui.hud.toggle();
            client.options.renderDistance().set(4);
            client.options.guiScale().set(2);
            client.gui.toastManager().clear();
        });
        context.getInput().resizeWindow(1600, 900);
        TestSingleplayerContext world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Phaze PaperDoll");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create();
        PaperDoll doll = PaperDoll.getInstance();
        var cosmetics = vorga.phazeclient.implement.cosmetics.CosmeticsState.getInstance();
        String hat = cosmetics.getSelectedHat();
        boolean worn = cosmetics.isHatEquipped();
        try {
            world.getConnection().waitForChunksRender();
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
                player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
            });
            context.waitFor(client -> client.player != null
                    && client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE));
            context.runOnClient(client -> {
                cosmetics.refreshCatalog();
                cosmetics.setSelectedHat("wrapped_gift_box_hat");
                cosmetics.setEquipped("wrapped_gift_box_hat", true);
                check(cosmetics.isHatEquipped(), "PaperDoll cosmetic fixture");
                doll.setStateSilent(true);
                doll.setHudScale(1.5F);
                doll.setHudX(0);
                doll.setHudY(0);
                client.player.setYRot(35);
                client.player.setYHeadRot(35);
                client.player.setXRot(25);
            });
            context.waitTicks(20);

            for (String mode : new String[]{PaperDoll.HEAD_FLOATY, PaperDoll.HEAD_LOCKED, PaperDoll.HEAD_STATIC_HORIZONTAL}) {
                context.runOnClient(client -> doll.headMode.setSelected(mode));
                context.waitTicks(5);
                System.out.println("PaperDoll screenshot: " + context.takeScreenshot("paper-doll-" + mode.toLowerCase(Locale.ROOT).replace(' ', '-')));
            }
            context.runOnClient(client -> doll.headMode.setSelected(PaperDoll.HEAD_FLOATY));

            context.getInput().holdKey(options -> options.keyShift);
            context.waitTicks(10);
            System.out.println("PaperDoll screenshot: " + context.takeScreenshot("paper-doll-sneaking"));
            context.getInput().releaseKey(options -> options.keyShift);
            context.waitTicks(10);

            context.runOnClient(PaperDollClientTest::checkStateRestored);

            context.runOnClient(client -> client.options.setCameraType(CameraType.THIRD_PERSON_BACK));
            context.runOnClient(client -> check(PaperDollRenderer.isHidden(client, doll, client.player), "hidden in F5"));
            context.runOnClient(client -> client.options.setCameraType(CameraType.FIRST_PERSON));
            context.runOnClient(client -> check(!PaperDollRenderer.isHidden(client, doll, client.player), "shown in first person"));

            context.runOnClient(client -> doll.autoHide.setValue(true));
            context.waitTicks(15);
            context.runOnClient(client -> check(PaperDollRenderer.isHidden(client, doll, client.player), "auto hide while idle"));
            context.runOnClient(client -> client.gui.setScreen(new ChatScreen("", false)));
            context.waitTicks(2);
            System.out.println("PaperDoll screenshot: " + context.takeScreenshot("paper-doll-chat-editor"));
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                doll.autoHide.setValue(false);
            });

            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                var source = player.createCommandSourceStack().withPermission(net.minecraft.server.permissions.PermissionSet.ALL_PERMISSIONS);
                server.getCommands().performPrefixedCommand(source, "summon minecraft:oak_boat ~ ~ ~");
                server.getCommands().performPrefixedCommand(source, "ride @s mount @e[type=minecraft:oak_boat,limit=1,sort=nearest]");
                server.getCommands().performPrefixedCommand(source, "effect give @s minecraft:glowing infinite 0 true");
            });
            context.waitFor(client -> client.player.isPassenger());
            context.waitTicks(20);
            System.out.println("PaperDoll screenshot: " + context.takeScreenshot("paper-doll-boat-glowing"));
            context.runOnClient(PaperDollClientTest::checkStateRestored);
            world.getServer().runOnServer(server -> {
                var player = server.getPlayerList().getPlayers().getFirst();
                player.stopRiding();
                player.removeAllEffects();
            });
            context.waitFor(client -> !client.player.isPassenger());
            context.waitTicks(10);

            for (boolean optimizer : new boolean[]{true, false}) {
                context.runOnClient(client -> HudOptimizer.getInstance().setStateSilent(optimizer));
                context.waitTicks(5);
                context.runOnClient(client -> bench(client, doll, optimizer));
            }
        } finally {
            context.runOnClient(client -> {
                cosmetics.setEquipped("wrapped_gift_box_hat", false);
                cosmetics.setSelectedHat(hat);
                if (worn) cosmetics.setEquipped(hat, true);
                doll.setStateSilent(false);
                client.gui.setScreen(null);
            });
            world.close();
        }
        System.out.println("PaperDoll client test finished");
    }

    private static void checkStateRestored(Minecraft client) {
        var player = client.player;
        float yaw = player.getYRot(), pitch = player.getXRot(), body = player.yBodyRot, head = player.yHeadRot;
        var velocity = player.getDeltaMovement();
        for (int i = 0; i < 3; i++) client.renderFrame(true);
        check(player.getYRot() == yaw && player.getXRot() == pitch, "yaw/pitch restored");
        check(player.yBodyRot == body && player.yHeadRot == head, "body/head yaw restored");
        check(player.getDeltaMovement() == velocity, "velocity restored");
        check(!PaperDollRenderer.isDrawing(), "outline suppression released");
        if (player.getVehicle() != null) {
            var vehicle = player.getVehicle();
            float vehicleYaw = vehicle.getYRot();
            client.renderFrame(true);
            check(vehicle.getYRot() == vehicleYaw, "vehicle yaw restored");
        }
    }

    private static void bench(Minecraft client, PaperDoll doll, boolean optimizer) {
        double[] without = new double[ROUNDS], with = new double[ROUNDS];
        for (int round = 0; round < ROUNDS; round++) {
            for (int pass = 0; pass < 2; pass++) {
                boolean enabled = (round + pass) % 2 == 0;
                doll.setStateSilent(enabled);
                for (int i = 0; i < 20; i++) client.renderFrame(true);
                HudPixels.awaitGpu();
                long start = System.nanoTime();
                for (int i = 0; i < FRAMES; i++) client.renderFrame(true);
                HudPixels.awaitGpu();
                double ms = (System.nanoTime() - start) / (double) FRAMES / 1_000_000.0;
                (enabled ? with : without)[round] = ms;
            }
        }
        doll.setStateSilent(true);
        double base = median(without), doll_ = median(with);
        System.out.printf(Locale.ROOT, "PaperDoll bench (HUD optimizer %s): without %.3f ms (%.0f fps), with %.3f ms (%.0f fps), cost %.3f ms%n",
                optimizer ? "on" : "off", base, 1000 / base, doll_, 1000 / doll_, doll_ - base);
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        return (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2.0;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError("PaperDoll: " + message);
    }
}
