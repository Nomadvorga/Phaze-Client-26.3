package vorga.phazeclient.implement.features.modules.graphics;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;

public final class OldAnimations extends Module {
    private static final OldAnimations INSTANCE = new OldAnimations();

    public final SectionSetting swordBlockSection = new SectionSetting("Sword Blocking");
    public final BooleanSetting swordBlocking = new BooleanSetting(
            "Sword Blocking",
            "Render sword in the classic 1.7 blocking pose when right-clicking or using a shield"
    ).setValue(true);

    public final SectionSetting swingSection = new SectionSetting("Swing & Equip");
    public final BooleanSetting oldSwing = new BooleanSetting(
            "1.7 Swing",
            "Classic 1.7/1.8 snappy swing curve and motion"
    ).setValue(true);
    public final BooleanSetting noReEquip = new BooleanSetting(
            "No Re-Equip",
            "Prevent item from lowering down when taking durability damage, consuming items, or attacking"
    ).setValue(true);
    public final ValueSetting swingSpeed = new ValueSetting(
            "Swing Speed",
            "Animation speed multiplier for hand swinging"
    ).range(0.5f, 2.0f).step(0.05f).setValue(1.0f).snapTo(1.0f, 0.05f);

    public final SectionSetting actionsSection = new SectionSetting("Actions");
    public final BooleanSetting oldBow = new BooleanSetting(
            "1.7 Bow",
            "Classic 1.7 straight bow pullback positioning"
    ).setValue(true);
    public final BooleanSetting oldRod = new BooleanSetting(
            "1.7 Rod",
            "Classic fishing rod held angle and position"
    ).setValue(false);

    public final SectionSetting sneakSection = new SectionSetting("Sneak");
    public final BooleanSetting oldSneak = new BooleanSetting(
            "1.7 Sneak",
            "Instant 1.7 camera eye height transition when crouching"
    ).setValue(false);

    private OldAnimations() {
        super("oldanimations", "Old Animations", ModuleCategory.OTHER);

        swordBlocking.setFullWidth(true);

        oldSwing.setFullWidth(true);
        noReEquip.setFullWidth(true);
        swingSpeed.setFullWidth(true);

        oldBow.setFullWidth(true);
        oldRod.setFullWidth(true);

        oldSneak.setFullWidth(true);

        setup(
                swordBlockSection, swordBlocking,
                swingSection, oldSwing, noReEquip, swingSpeed,
                actionsSection, oldBow, oldRod,
                sneakSection, oldSneak
        );
    }

    public static OldAnimations getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Classic 1.7 / 1.8 combat animations, sword blocking, smooth re-equip and bow";
    }

    @Override
    public String getIcon() {
        return "old_animations.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    @Override
    public boolean isCanBind() {
        return false;
    }


    public static boolean isPlayerSwordBlocking(Player player) {
        if (player == null) return false;
        ItemStack main = player.getMainHandItem();
        if (!main.is(net.minecraft.tags.ItemTags.SWORDS)) return false;

        if (player.isUsingItem()) {
            ItemStack active = player.getUseItem();
            if (active.getItem() instanceof net.minecraft.world.item.ShieldItem || active.is(net.minecraft.tags.ItemTags.SWORDS)) {
                return true;
            }
            if (active.getUseAnimation() == net.minecraft.world.item.ItemUseAnimation.EAT || active.getUseAnimation() == net.minecraft.world.item.ItemUseAnimation.DRINK) {
                return false;
            }
        }

        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (player == mc.player && mc.gui.screen() == null && mc.options != null && mc.options.keyUse != null && mc.options.keyUse.isDown()) {
            ItemStack off = player.getOffhandItem();
            if (player.isUsingItem() && (off.getUseAnimation() == net.minecraft.world.item.ItemUseAnimation.EAT || off.getUseAnimation() == net.minecraft.world.item.ItemUseAnimation.DRINK)) {
                return false;
            }
            return true;
        }

        return false;
    }

    public static boolean isSwordBlockingActive(Player player) {
        OldAnimations mod = getInstance();
        if (mod == null || !mod.isEnabled() || !mod.swordBlocking.isValue()) {
            return false;
        }
        return isPlayerSwordBlocking(player);
    }

    public static void renderSwordBlock(PoseStack matrices, int armSign, float swingProgress) {
        if (swingProgress > 0.0F) {
            float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
            matrices.translate(armSign * -g * 0.2F, Mth.sin(Mth.sqrt(swingProgress) * (float) (Math.PI * 2)) * 0.1F, -g * 0.1F);
        }

        matrices.translate(armSign * -0.14142136F, 0.08F, 0.14142136F);
        matrices.rotate(Axis.XP.rotationDegrees(-102.25F));
        matrices.rotate(Axis.YP.rotationDegrees(armSign * 13.365F));
        matrices.rotate(Axis.ZP.rotationDegrees(armSign * 78.05F));

        if (swingProgress > 0.0F) {
            float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
            matrices.rotate(Axis.XP.rotationDegrees(g * -25.0F));
            matrices.rotate(Axis.YP.rotationDegrees(armSign * g * 15.0F));
        }
    }

    public static void renderOldSwing(PoseStack matrices, int armSign, float swingProgress) {
        float f = -0.4F * Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        float g = 0.2F * Mth.sin(Mth.sqrt(swingProgress) * (float) (Math.PI * 2));
        float h = -0.2F * Mth.sin(swingProgress * (float) Math.PI);
        matrices.translate(armSign * f, g, h);

        float sin1 = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        float sinSqrt = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        matrices.rotate(Axis.YP.rotationDegrees(armSign * (45.0F + sin1 * -20.0F)));
        matrices.rotate(Axis.ZP.rotationDegrees(armSign * sinSqrt * -20.0F));
        matrices.rotate(Axis.XP.rotationDegrees(sinSqrt * -80.0F));

        matrices.rotate(Axis.YP.rotationDegrees(armSign * -45.0F));
    }
    public static void renderSwordBlock(PoseStack matrices, HumanoidArm arm, int armSign, float equipProgress) {
        renderSwordBlock(matrices, arm, armSign, equipProgress, 0.0F);
    }

    public static void renderSwordBlock(PoseStack matrices, HumanoidArm arm, int armSign, float equipProgress, float swingProgress) {
        matrices.translate(armSign * 0.56F, -0.52F + equipProgress * -0.6F, -0.72F);

        if (swingProgress > 0.0F) {
            float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
            matrices.translate(armSign * -g * 0.2F, Mth.sin(Mth.sqrt(swingProgress) * (float) (Math.PI * 2)) * 0.1F, -g * 0.1F);
        }

        matrices.translate(armSign * -0.14142136F, 0.08F, 0.14142136F);
        matrices.rotate(Axis.XP.rotationDegrees(-102.25F));
        matrices.rotate(Axis.YP.rotationDegrees(armSign * 13.365F));
        matrices.rotate(Axis.ZP.rotationDegrees(armSign * 78.05F));

        if (swingProgress > 0.0F) {
            float g = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
            matrices.rotate(Axis.XP.rotationDegrees(g * -25.0F));
            matrices.rotate(Axis.YP.rotationDegrees(armSign * g * 15.0F));
        }
    }

    public static void renderOldSwing(
            PoseStack matrices,
            HumanoidArm arm,
            int armSign,
            float swingProgress,
            float equipProgress
    ) {
        float f = -0.4F * Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        float g = 0.2F * Mth.sin(Mth.sqrt(swingProgress) * (float) (Math.PI * 2));
        float h = -0.2F * Mth.sin(swingProgress * (float) Math.PI);
        matrices.translate(armSign * f, g, h);

        matrices.translate(armSign * 0.56F, -0.52F + equipProgress * -0.6F, -0.72F);

        float sin1 = Mth.sin(swingProgress * swingProgress * (float) Math.PI);
        float sinSqrt = Mth.sin(Mth.sqrt(swingProgress) * (float) Math.PI);
        matrices.rotate(Axis.YP.rotationDegrees(armSign * (45.0F + sin1 * -20.0F)));
        matrices.rotate(Axis.ZP.rotationDegrees(armSign * sinSqrt * -20.0F));
        matrices.rotate(Axis.XP.rotationDegrees(sinSqrt * -80.0F));

        matrices.rotate(Axis.YP.rotationDegrees(armSign * -45.0F));
    }
}
