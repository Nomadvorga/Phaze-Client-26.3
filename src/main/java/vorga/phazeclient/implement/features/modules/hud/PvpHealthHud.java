package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.lang.ref.WeakReference;

public final class PvpHealthHud extends PvpStatsHud {
    private static final PvpHealthHud INSTANCE = new PvpHealthHud();
    private WeakReference<LocalPlayer> tracked = new WeakReference<>(null);
    private float lastHealth = Float.NaN;

    public static PvpHealthHud getInstance() { return INSTANCE; }

    private PvpHealthHud() {
        super("pvp_health_hud", "PvP Health", "Health", -1, "Lost Health", "Recovered Health", "Gapples Used", "Potions Used");
    }

    @Override public String getIcon() { return "pvp_health_hud.png"; }
    @Override public String getDescription() { return "Tracks health lost and recovered, golden apples eaten and healing potions used"; }

    @Override public void deactivate() {
        tracked.clear();
        lastHealth = Float.NaN;
        super.deactivate();
    }

    @Override protected void sampleTick(Minecraft client) {
        sample(client.player);
    }

    public void onHealthUpdate(LocalPlayer player) {
        if (player == Minecraft.getInstance().player && isEnabled()) sample(player);
    }

    private void sample(LocalPlayer player) {
        if (player == null) {
            tracked.clear();
            lastHealth = Float.NaN;
            return;
        }
        float health = player.getHealth();
        if (!tracked.refersTo(player)) {
            // The first value after joining or respawning is a baseline, not a heal.
            tracked = new WeakReference<>(player);
        } else if (Float.isFinite(health) && Float.isFinite(lastHealth) && health != lastHealth) {
            double delta = (double) health - lastHealth;
            record(delta < 0 ? 0 : 1, Math.abs(delta));
        }
        lastHealth = health;
    }

    public void onItemUsed(ItemStack stack) {
        if (!isEnabled() || stack.isEmpty()) return;
        if (stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) {
            record(2, 1);
            return;
        }
        if (!stack.is(Items.POTION) && !stack.is(Items.SPLASH_POTION) && !stack.is(Items.LINGERING_POTION)) return;
        var contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return;
        for (var effect : contents.getAllEffects()) {
            if (MobEffects.INSTANT_HEALTH.equals(effect.getEffect())) {
                record(3, 1);
                return;
            }
        }
    }

    @Override protected String formatStat(int index, double[] values) {
        if (index >= 2) return Long.toString((long) values[index]);
        return Double.toString(Math.round(values[index] * 100) / 100.0);
    }
}
