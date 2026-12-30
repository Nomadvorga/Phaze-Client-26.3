package vorga.phazeclient.fps;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.server.MinecraftServer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.gamerules.GameRules;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.system.hud.BatchedHudBuffer;
import vorga.phazeclient.core.Main;
import vorga.phazeclient.implement.features.modules.hud.PaperDoll;
import vorga.phazeclient.implement.features.modules.hud.RectHudModule;
import vorga.phazeclient.implement.features.modules.hud.TitlesHud;

import java.util.List;
import java.util.Set;

/** Shared exclusively by the isolated GameTest suite and the optional tester distribution. */
public record HudWorkload(boolean off, boolean chat, float scale, boolean background, int radius,
                          int rounding, boolean border, HudSelection selection, String only) {
    public static final long SEED = 47450620261202L;

    public static boolean isHud(Module module) {
        return module instanceof RectHudModule || module.getCategory() == ModuleCategory.HUD
                || module.getSecondaryCategory() == ModuleCategory.HUD;
    }

    public List<String> configure(Minecraft client) {
        client.gui.setScreen(chat() ? new ChatScreen("", false) : null);
        var modules = Main.getInstance().getModuleProvider().getModules();
        for (Module module : modules) {
            if (module instanceof RectHudModule panel) {
                panel.resetHudTransform();
                panel.setHudScale(scale());
                check(panel.getHudScale() == scale(), "Scale mismatch " + panel.getName());
                panel.showWhileTyping.setValue(false);
                panel.background.setValue(background());
                panel.backgroundBlurRadius.setValue(radius());
                panel.cornerRounding.setValue(rounding());
                panel.border.setValue(border());
                check(panel.drawsBackground() == background() && panel.backgroundBlurRadius.getValue() == radius()
                        && panel.cornerRounding.getValue() == rounding(), "Effects mismatch " + panel.getName());
                panel.borderThickness.setValue(1);
                panel.textColor.setColor(0xFFFFFFFF);
                boolean enabled = !off && selection.includes(module.getIdentifier())
                        && (only == null || only.equals(module.getIdentifier()));
                panel.setStateSilent(enabled);
                check(panel.isEnabled() == enabled, "Widget enable mismatch " + panel.getName());
            } else {
                boolean hud = isHud(module);
                boolean enabled = !off && only == null && selection == HudSelection.ALL && hud;
                module.setStateSilent(enabled);
                check(!hud || enabled == module.isEnabled(), "HUD module state mismatch " + module.getName());
            }
        }
        TitlesHud.getInstance().preview.setValue(true);
        PaperDoll.getInstance().autoHide.setValue(false);
        PaperDoll.getInstance().hideDuringScreens.setValue(false);
        client.gui.toastManager().clear();
        client.getFramerateLimitTracker().onInputReceived();
        BatchedHudBuffer.INSTANCE.invalidate();
        var panels = modules.stream().filter(m -> m instanceof RectHudModule && m.isEnabled()).map(Module::getName).toList();
        if (only != null) check(panels.size() == 1, "Missing widget " + only);
        else if (selection == HudSelection.COMPLEX) check(panels.size() == HudSelection.SPECIALIZED.size(), "Incomplete complex HUD group");
        return panels;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new IllegalStateException(message);
    }

    public static void prepareWorld(MinecraftServer server) {
        var level = server.overworld();
        level.getGameRules().set(GameRules.ADVANCE_TIME, false, server);
        level.getGameRules().set(GameRules.ADVANCE_WEATHER, false, server);
        level.getGameRules().set(GameRules.SPAWN_MOBS, false, server);
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time set 6000");
        server.setWeatherParameters(0, 0, false, false);
        for (int x = -24; x <= 24; x++) for (int z = -24; z <= 24; z++)
            level.setBlock(new BlockPos(x, 80, z), ((x + z) % 2 == 0 ? Blocks.STONE : Blocks.STONE_BRICKS).defaultBlockState(), 3);
        for (int x = -6; x <= 6; x++) for (int y = 81; y <= 85; y++)
            level.setBlock(new BlockPos(x, y, 4), (x % 2 == 0 ? Blocks.OAK_PLANKS : Blocks.STONE_BRICKS).defaultBlockState(), 3);
        var player = server.getPlayerList().getPlayers().getFirst();
        player.teleportTo(level, 0.5, 81, 0.5, Set.of(), 0, 0, false);
        player.removeAllEffects();
        player.addEffect(new MobEffectInstance(MobEffects.SPEED, -1, 1, false, false, true));
        player.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, -1, 0, false, false, true));
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
        player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
        player.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.DIAMOND_LEGGINGS));
        player.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
        Item[] items = {Items.DIAMOND, Items.GOLD_INGOT, Items.IRON_INGOT, Items.GRASS_BLOCK, Items.OAK_LOG,
                Items.STONE, Items.APPLE, Items.EMERALD, Items.REDSTONE};
        for (int slot = 0; slot < 36; slot++) player.getInventory().setItem(slot, new ItemStack(items[slot % items.length], 64));
        player.getInventory().setSelectedSlot(0);
        player.setExperienceLevels(30);
        player.setHealth(20);
        player.getFoodData().setFoodLevel(20);
        player.containerMenu.broadcastChanges();
    }
}
