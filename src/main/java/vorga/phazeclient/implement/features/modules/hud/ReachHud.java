package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.AABB;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

public final class ReachHud extends RectHudModule {

    private static final long RESET_TIMEOUT_MS = 5_000L;

    private static final ReachHud INSTANCE = new ReachHud();

    private final DecimalFormat distance = new DecimalFormat("0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
    private String lastReach = "0";

    private long lastHitTimeMillis = 0L;


    public final BooleanSetting reverseOrder = new BooleanSetting("Reverse Order", "Add \"Reach:\" prefix instead of just \"X blocks\"").setValue(false);

    public final BooleanSetting hideZero = new BooleanSetting("Hide Zero", "Hide the panel between recorded hits").setValue(false);
    public final BooleanSetting highlightAttackablePlayers = new BooleanSetting("Highlight Attackable Players",
            "Tint the player under your crosshair within attack range").setValue(false);
    public final ColorSetting highlightColor = new ColorSetting("Highlight Color", "Tint and intensity for the targeted player")
            .value(0x4D00FF00).visible(highlightAttackablePlayers::isValue);

    public static ReachHud getInstance() {
        return INSTANCE;
    }

    private ReachHud() {
        super("reach_hud", "Reach HUD");
        setupTextPanel(40, 65, 72);
        setup(new SectionSetting("Reach Display"), reverseOrder, hideZero,
                new SectionSetting("Highlight"), highlightAttackablePlayers, highlightColor);
        pair(reverseOrder, hideZero);
        pair(highlightAttackablePlayers, highlightColor);
    }

    @Override
    public String getDescription() {
        return "Shows hit distance on HUD";
    }

    @Override
    public String getIcon() {
        return "reach_hud.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    public void recordHitDistance(Player player, Entity target) {
        if (player == null || target == null) {
            return;
        }

        Vec3 eyePos = player.getEyePosition();
        AABB box = target.getBoundingBox();
        double closestX = Mth.clamp(eyePos.x, box.minX, box.maxX);
        double closestY = Mth.clamp(eyePos.y, box.minY, box.maxY);
        double closestZ = Mth.clamp(eyePos.z, box.minZ, box.maxZ);

        double dx = eyePos.x - closestX;
        double dy = eyePos.y - closestY;
        double dz = eyePos.z - closestZ;
        this.lastReach = formatDistance(Math.sqrt(dx * dx + dy * dy + dz * dz));
        this.lastHitTimeMillis = System.currentTimeMillis();
    }

    public void notifyAirSwing() {
        this.lastReach = "0";
        this.lastHitTimeMillis = 0L;
    }

    public String getFormattedReach() {
        return getFormattedReach(false);
    }

    public String getFormattedReach(boolean preview) {

        if (lastHitTimeMillis > 0L
                && System.currentTimeMillis() - lastHitTimeMillis > RESET_TIMEOUT_MS) {
            notifyAirSwing();
        }

        if (!preview && hideZero.isValue() && lastReach.equals("0")) return "";
        return reverseOrder.isValue() ? "Reach: " + lastReach : lastReach + " blocks";
    }

    public String formatDistance(double blocks) {
        return distance.format(blocks);
    }

    public int playerTint(Minecraft client, int id, int original) {
        if (!isEnabled() || !highlightAttackablePlayers.isValue()
                || !(client.hitResult instanceof EntityHitResult hit)
                || !(hit.getEntity() instanceof Player target) || target.getId() != id) return original;
        Player viewer = client.player;
        if (viewer == null || viewer == target || viewer.isSpectator() || target.isSpectator()
                || !target.isAlive() || !target.isAttackable() || target.isInvisibleTo(viewer)
                || !viewer.canHarmPlayer(target) || !viewer.isWithinAttackRange(viewer.getMainHandItem(), target.getBoundingBox(), 0)) return original;
        return tint(original, highlightColor.getColor());
    }

    public static int tint(int original, int highlight) {
        return ARGB.srgbLerp(ARGB.alphaFloat(highlight), original,
                ARGB.color(ARGB.alpha(original), highlight));
    }
}
