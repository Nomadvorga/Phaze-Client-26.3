package vorga.phazeclient.implement.features.modules.hud;

import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.helpers.TextureHelper;

public final class Saturation extends RectHudModule implements HudContent {
    private static final Saturation INSTANCE = new Saturation();
    public static Saturation getInstance() { return INSTANCE; }

    public final BooleanSetting overlay = new BooleanSetting("Saturation Overlay", "Draw current saturation on the hunger bar").setValue(true);
    public final BooleanSetting foodTooltip = new BooleanSetting("Food Tooltip", "Display nutrition and saturation in food tooltips").setValue(true);
    public final BooleanSetting heldHunger = new BooleanSetting("Held Item Hunger", "Preview how much hunger a held food restores").setValue(true);
    public final BooleanSetting heldSaturation = new BooleanSetting("Held Item Saturation", "Preview the saturation restored after eating").setValue(true);
    public final BooleanSetting numberHud = new BooleanSetting("Saturation Number", "Show saturation in a movable text panel").setValue(false);
    public final SelectSetting style = new SelectSetting("Style", "Saturation bar style")
            .value("Yellow Bar", "Second Hunger Bar").selected("Yellow Bar")
            .visible(() -> overlay.isValue() || heldSaturation.isValue());

    private int pulseStart = Integer.MIN_VALUE;

    private Saturation() {
        super("saturation", "Saturation", 0, 0, 1);
        removeSetting(showBrackets);
        removeSetting(bracketColor);
        setupTextPanel(40, 62);
        style.setFullWidth(true);
        setup(new SectionSetting("Food"), overlay, numberHud, style, foodTooltip,
                new SectionSetting("Held Item"), heldHunger, heldSaturation);
        pair(overlay, numberHud);
        pair(heldHunger, heldSaturation);
        ClientTooltipComponentCallback.EVENT.register(data -> data instanceof FoodTooltip food ? food : null);
    }

    @Override public String getDescription() { return "Displays saturation and previews the effect of eating food"; }
    @Override public String getIcon() { return "saturation.png"; }
    @Override public float getIconSize() { return 21.0F; }
    @Override public boolean isCanBind() { return false; }

    private String value(Minecraft client, boolean editing) {
        return editing ? "0" : Integer.toString((int) Math.ceil(client.player.getFoodData().getSaturationLevel()));
    }

    @Override public Bounds measure(Minecraft client, boolean editing) {
        if (!editing && (!numberHud.isValue() || client.player == null)) return null;
        return new Bounds((int) Math.ceil(textPanelWidth(client.font.width(value(client, editing)))),
                (int) Math.ceil(textPanelHeight(client.font.lineHeight)));
    }

    @Override public void paint(PhazeGraphics context, Minecraft client, boolean editing) {
        Bounds box = measure(client, editing);
        if (box == null) return;
        String text = value(client, editing);
        context.drawString(client.font, text, (box.width() - client.font.width(text)) / 2,
                (box.height() - client.font.lineHeight + 1) / 2, textColor.getColor(), textShadow.isValue());
    }

    public boolean secondBar() { return "Second Hunger Bar".equals(style.getSelected()); }

    private static ItemStack heldFood(Player player) {
        ItemStack stack = player.isUsingItem() ? player.getUseItem() : player.getMainHandItem();
        return stack.has(DataComponents.FOOD) ? stack : player.getOffhandItem();
    }

    private static boolean harmful(ItemStack stack) {
        var consumable = stack.get(DataComponents.CONSUMABLE);
        if (consumable == null) return false;
        for (var effect : consumable.onConsumeEffects()) {
            if (effect instanceof ApplyStatusEffectsConsumeEffect applied) {
                for (var status : applied.effects()) {
                    if (status.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) return true;
                }
            }
        }
        return false;
    }

    public boolean needsSecondRow(Player player) {
        if (!isEnabled() || !secondBar() || player.isPassenger()) return false;
        if (overlay.isValue() && player.getFoodData().getSaturationLevel() > 0) return true;
        FoodProperties food = heldFood(player).get(DataComponents.FOOD);
        return heldSaturation.isValue() && food != null && food.saturation() > 0 && player.canEat(food.canAlwaysEat());
    }

    public void drawBars(PhazeGraphics context, Player player, int ticks) {
        if (player.isPassenger()) return;
        var hunger = player.getFoodData();
        float current = hunger.getSaturationLevel();
        int right = context.guiWidth() / 2 + 91;
        int y = context.guiHeight() - 39;
        boolean second = secondBar();
        if (overlay.isValue()) drawSaturation(context, right, y, 0, current, -1, second);
        ItemStack stack = heldFood(player);
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null || !player.canEat(food.canAlwaysEat())) {
            pulseStart = Integer.MIN_VALUE;
            return;
        }
        if (pulseStart == Integer.MIN_VALUE || ticks < pulseStart) pulseStart = ticks;
        int phase = (ticks - pulseStart + 4) % 32;
        int opacity = Math.clamp(12 - Math.abs(16 - phase), 0, 8);
        if (opacity == 0) return;
        int tint = (Math.round(0.65F * 255 * opacity / 8) << 24) | 0xFFFFFF;
        int start = hunger.getFoodLevel();
        int end = start + Math.clamp(food.nutrition(), 0, 20 - start);
        if (heldHunger.isValue() && start < end) {
            boolean bad = harmful(stack);
            for (int i = start / 2; i * 2 < end; i++) {
                drawFood(context, right - 9 - i * 8, y, end - i * 2, bad, tint);
            }
        }
        if (heldSaturation.isValue()) {
            drawSaturation(context, right, y, current, Math.min(end, current + food.saturation()), tint, second);
        }
    }

    private static void drawSaturation(PhazeGraphics context, int right, int y, float start, float end, int tint, boolean second) {
        if (start >= end) return;
        for (int i = Math.max(0, (int) (start / 2)); i < 10 && i * 2 < end; i++) {
            int x = right - 9 - i * 8;
            float points = end - 2 * i;
            if (second) drawFood(context, x, y - 10, points, false, tint);
            else drawOutline(context, x, y, points, tint);
        }
    }

    private static void drawFood(PhazeGraphics context, int x, int y, float points, boolean bad, int tint) {
        Identifier bg = bad ? TextureHelper.FOOD_EMPTY_HUNGER_TEXTURE : TextureHelper.FOOD_EMPTY_TEXTURE;
        Identifier icon = TextureHelper.getFoodTexture(bad, points > 1 ? TextureHelper.FoodType.FULL : TextureHelper.FoodType.HALF);
        context.blitSprite(PhazeGraphics.Layer.TEXTURED, bg, x, y, 9, 9, tint);
        context.blitSprite(PhazeGraphics.Layer.TEXTURED, icon, x, y, 9, 9, tint);
    }

    private static void drawOutline(PhazeGraphics context, int x, int y, float points, int tint) {
        int tile = points >= 2 ? 3 : points > 1 ? 2 : points > 0.5F ? 1 : 0;
        context.blit(PhazeGraphics.Layer.TEXTURED, TextureHelper.MOD_ICONS, x, y, tile * 9, 0, 9, 9, 256, 256, tint);
    }

    public TooltipComponent tooltip(ItemStack stack) {
        if (!isEnabled() || !foodTooltip.isValue()) return null;
        var lore = stack.get(DataComponents.LORE);
        if (lore != null && !lore.lines().isEmpty()) return null;
        FoodProperties food = stack.get(DataComponents.FOOD);
        if (food == null || food.nutrition() <= 0) return null;
        return new FoodTooltip(food, harmful(stack));
    }

    private record FoodTooltip(FoodProperties food, boolean bad) implements TooltipComponent, ClientTooltipComponent {
        private static int icons(float points) { return (int) Math.ceil(points * 0.5); }
        private static boolean condensed(int count) { return count <= 0 || count > 10; }
        private static int width(Font font, int count) {
            return condensed(count) ? 10 + font.width("x" + count) : count * 9;
        }
        public int getWidth(Font font) {
            return Math.max(width(font, icons(food.nutrition())), width(font, icons(food.saturation())));
        }
        public int getHeight(Font font) { return 20; }
        public void drawItems(Font font, int x, int y, int w, int h, PhazeGraphics context) {
            row(context, font, x, y, food.nutrition(), true);
            row(context, font, x, y + 10, food.saturation(), false);
        }
        private void row(PhazeGraphics context, Font font, int x, int y, float points, boolean hunger) {
            int count = icons(points);
            if (condensed(count)) {
                context.drawString(font, "x" + count, x + 10, y, 0xFFAAAAAA, false);
                count = 1;
            }
            for (int i = 0; i < count; i++) {
                int left = x + (count - 1 - i) * 9;
                if (hunger) drawFood(context, left, y, points - i * 2, bad, -1);
                else drawOutline(context, left, y, points - i * 2, points == 0 ? 0x80FFFFFF : -1);
            }
        }
    }
}

