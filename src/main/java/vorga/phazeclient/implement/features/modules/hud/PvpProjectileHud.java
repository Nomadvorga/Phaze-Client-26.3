package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.SpectralArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import vorga.phazeclient.mixins.PvpArrowAccessor;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

/** Track outcomes for the local player's shots without scanning the world's entities. */
public final class PvpProjectileHud extends PvpStatsHud {
    private static final PvpProjectileHud INSTANCE = new PvpProjectileHud();
    private static final int HITS = 0, HOOKS = 1, THROWS = 2, PEARLS = 3, SHOTS = 4, CASTS = 5;
    private final Set<Integer> airborne = new HashSet<>();
    private WeakReference<LocalPlayer> owner = new WeakReference<>(null);
    private int cast = -1;

    public static PvpProjectileHud getInstance() { return INSTANCE; }

    private PvpProjectileHud() {
        super("pvp_projectile_hud", "PvP Projectiles", "Projectiles", -1, "Bow Accuracy", "Rod Accuracy", "Eggs / Snowballs", "Pearls Used");
    }

    @Override public String getIcon() { return "pvp_projectile_hud.png"; }
    @Override public String getDescription() { return "Shows arrow hits, successful hooks and how many eggs, snowballs and pearls you threw"; }

    @Override protected String formatStat(int index, double[] values) {
        return switch (index) {
            case HITS -> percent(values[HITS], values[SHOTS]);
            case HOOKS -> percent(values[HOOKS], values[CASTS]);
            default -> Long.toString((long) values[index]);
        };
    }

    @Override public void deactivate() {
        owner.clear();
        clearPending();
        super.deactivate();
    }

    private void clearPending() {
        airborne.clear();
        cast = -1;
    }

    private boolean active(Minecraft client) {
        if (!owner.refersTo(client.player)) {
            clearPending();
            owner = new WeakReference<>(client.player);
        }
        return client.level != null && client.player != null;
    }

    public void onItemUsed(ItemStack original) {
        if (!isEnabled() || original.isEmpty()) return;
        if (original.is(Items.ENDER_PEARL)) record(PEARLS, 1);
        else if (original.is(Items.EGG) || original.is(Items.BROWN_EGG)
                || original.is(Items.BLUE_EGG) || original.is(Items.SNOWBALL)) record(THROWS, 1);
    }

    public void onSpawn(Minecraft client, int id) {
        if (!isEnabled() || !active(client)) return;
        airborne.remove(id);
        if (cast == id) cast = -1;
        Entity entity = client.level.getEntity(id);
        if (entity instanceof FishingHook hook && hook.getPlayerOwner() == client.player) {
            cast = id;
            record(CASTS, 1);
        } else if (entity instanceof AbstractArrow arrow
                && (arrow instanceof Arrow || arrow instanceof SpectralArrow)
                && arrow.getOwner() == client.player && arrow.distanceToSqr(client.player) <= 25) {
            airborne.add(id);
        }
    }

    public void onDamage(Minecraft client, int directId, int attackerId) {
        if (!isEnabled() || !active(client) || attackerId != client.player.getId()) return;
        // Count a piercing arrow only once, even when several targets take damage.
        if (airborne.remove(directId)) {
            record(SHOTS, 1);
            record(HITS, 1);
        }
    }

    @Override protected void sampleTick(Minecraft client) {
        if (!active(client)) return;
        if (cast != -1) {
            FishingHook hook = client.player.fishing;
            if (hook == null || hook.getId() != cast) cast = -1;
            else if (hook.getHookedIn() != null) {
                record(HOOKS, 1);
                cast = -1;
            }
        }
        if (airborne.isEmpty()) return;
        var shots = airborne.iterator();
        while (shots.hasNext()) {
            Entity arrow = client.level.getEntity(shots.next());
            // A projectile unloaded before impact has no confirmed outcome.
            if (!(arrow instanceof PvpArrowAccessor state) || arrow.isRemoved()) shots.remove();
            else if (state.phaze$embedded()) {
                shots.remove();
                record(SHOTS, 1);
            }
        }
    }
}
