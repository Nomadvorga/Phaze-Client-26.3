package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;

import java.lang.ref.WeakReference;

/** Accuracy measures aim on a swing. Combos require damage feedback from the server. */
public final class PvpMeleeHud extends PvpStatsHud {
    private static final PvpMeleeHud INSTANCE = new PvpMeleeHud();
    private static final int HITS = 0, TAKEN = 1, BEST = 2, TAP_HITS = 3, SWINGS = 4, TAP_SWINGS = 5;
    private final Streak streak = new Streak();
    private WeakReference<LocalPlayer> owner = new WeakReference<>(null);

    public static PvpMeleeHud getInstance() { return INSTANCE; }

    private PvpMeleeHud() {
        super("pvp_melee_hud", "PvP Melee", "Melee", BEST, "Hit Accuracy", "Hits Taken", "Longest Combo", "W-Tap Accuracy");
    }

    @Override public String getIcon() { return "pvp_melee_hud.png"; }
    @Override public String getDescription() { return "Shows swing accuracy, hits taken, your best melee combo and W-tap accuracy"; }

    @Override protected String formatStat(int index, double[] values) {
        return switch (index) {
            case HITS -> percent(values[HITS], values[SWINGS]);
            case TAP_HITS -> percent(values[TAP_HITS], values[TAP_SWINGS]);
            default -> Long.toString((long) values[index]);
        };
    }

    @Override public void deactivate() {
        owner.clear();
        streak.reset();
        super.deactivate();
    }

    private boolean active(LocalPlayer player) {
        if (!owner.refersTo(player)) {
            owner = new WeakReference<>(player);
            streak.reset();
        }
        return player != null && !player.isSpectator() && player.isAlive();
    }

    @Override protected void sampleTick(Minecraft client) {
        if (!active(client.player)) streak.reset();
        else if (client.gui.screen() != null) streak.clearTap();
    }

    public void onForward(Minecraft client, boolean pressed) {
        if (isEnabled() && active(client.player) && client.gui.screen() == null) {
            streak.forward(client.player.tickCount, pressed);
        }
    }

    public void onSwing(Minecraft client) {
        if (!isEnabled() || !active(client.player)) return;
        boolean tapped = streak.consumeTap(client.player.tickCount);
        boolean hit = client.hitResult instanceof EntityHitResult;
        if (client.hitResult instanceof EntityHitResult crosshair) {
            if (!(crosshair.getEntity() instanceof Player target) || target == client.player) return;
            streak.aimed(client.player.tickCount, target.getId());
            record(HITS, 1);
        }
        record(SWINGS, 1);
        if (tapped) {
            record(TAP_SWINGS, 1);
            if (hit) record(TAP_HITS, 1);
        }
    }

    public void onDamage(LocalPlayer self, Player victim, DamageSource damage) {
        if (!isEnabled() || !active(self)) return;
        if (!damage.is(DamageTypes.PLAYER_ATTACK) && !damage.is(DamageTypes.GENERIC)) return;
        if (victim == self) {
            record(TAKEN, 1);
            streak.reset();
        } else if ((damage.getEntity() == self || damage.getEntity() == null)
                && streak.confirm(self.tickCount, victim.getId())) {
            record(BEST, streak.count());
        }
    }

    /** A quick forward release/repress qualifies only the next swing. */
    static final class Streak {
        private static final int WINDOW = 4;
        private int released = -1, tapped = -1, attempted = -1, target, combo;

        void clearTap() { released = tapped = -1; }
        void reset() {
            clearTap();
            attempted = -1;
            combo = 0;
        }
        private static boolean recent(int now, int when) {
            return when >= 0 && now >= when && now - when <= WINDOW;
        }
        void forward(int tick, boolean pressed) {
            tapped = pressed && recent(tick, released) ? tick : -1;
            released = pressed ? -1 : tick;
        }
        boolean consumeTap(int tick) {
            boolean valid = recent(tick, tapped);
            clearTap();
            return valid;
        }
        void aimed(int tick, int id) {
            attempted = tick;
            target = id;
        }
        boolean confirm(int tick, int id) {
            if (target != id || !recent(tick, attempted)) return false;
            attempted = -1;
            combo++;
            return true;
        }
        int count() { return combo; }
    }
}
