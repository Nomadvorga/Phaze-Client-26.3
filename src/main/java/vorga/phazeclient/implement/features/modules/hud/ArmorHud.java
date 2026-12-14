package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import vorga.phazeclient.api.system.hud.HudBuffer;
import vorga.phazeclient.implement.menu.MenuPalettes;

public final class ArmorHud extends Module {
    private static final ArmorHud INSTANCE = new ArmorHud();
    private static final float DEFAULT_HUD_X = 22.0f;
    private static final float DEFAULT_HUD_Y = 60.0f;
    private static final float DEFAULT_HUD_SCALE = 1.0f;
    private static final float MIN_HUD_SCALE = 0.5f;

    public final SectionSetting mainSection = new SectionSetting("General");
    public final BooleanSetting textShadow = new BooleanSetting("Text Shadow", "Draw text with vanilla shadow").setValue(true);
    public final BooleanSetting background = new BooleanSetting("Background", "Draw scoreboard-style background").setValue(false);
    public final SelectSetting backgroundPreset = RectHudModule.createBackgroundPreset(background);
    public final ValueSetting colorBrightness = new ValueSetting("Color Brightness", "Adjust main color brightness")
            .range(0, 200)
            .setValue(100)
            .visible(() -> background.isValue() && !isVanillaPreset() && !isCustomColorPreset());
    public final ValueSetting backgroundOpacity = new ValueSetting("Background Opacity", "Custom background opacity")
            .range(0, 100)
            .setValue(30)
            .visible(() -> background.isValue() && !isVanillaPreset());
    public final ColorSetting customBackgroundColor = new ColorSetting("Custom Background Color", "Color used by the custom HUD background")
            .value(0xFF203447)
            .noAlpha()
            .popupRow()
            .visible(() -> background.isValue() && isCustomColorPreset());
    public final ValueSetting backgroundBlurRadius = new ValueSetting("Background Blur Radius", "Blur radius for HUD background")
            .range(0.0f, 32.0f)
            .step(0.25f)
            .setValue(0)
            .visible(() -> background.isValue());
    public final SectionSetting colorSection = new SectionSetting("Color Settings")
            .visible(() -> background.isValue());
    public final SectionSetting otherSection = new SectionSetting("Other");
    public final ValueSetting cornerRounding = new ValueSetting("Corner Rounding", "Round this HUD background's corners")
            .range(0.0F, 10.0F)
            .step(0.5F)
            .setValue(0.0F)
            .visible(() -> background.isValue());
    public final SelectSetting durabilityMode = new SelectSetting("Durability Mode", "How to display armor durability")
            .value("Units", "Percent")
            .selected("Units");

    /**
     * Color the durability number red/yellow/green based on remaining
     * percentage. Boundaries match the user spec exactly:
     * <ul>
     *   <li>&gt; 75% durability: green - "fresh"</li>
     *   <li>26-75% durability: yellow - "halfway"</li>
     *   <li>&le; 25% durability: red - "needs replacement"</li>
     * </ul>
     * Default OFF so users get the historical white-on-background
     * look unless they opt in. Note that the directionality is the
     * inverse of the Cooldowns module (high = good for armor, high
     * = bad for cooldown), so the colour stops are reversed.
     */
    public final BooleanSetting colorByDurability = new BooleanSetting(
            "Color By Durability",
            "Color the durability number red/yellow/green based on remaining armor percentage"
    ).setValue(false);

    private final HudBuffer hudBuffer = new HudBuffer();

    private float hudX = DEFAULT_HUD_X;
    private float hudY = DEFAULT_HUD_Y;
    private float hudScale = DEFAULT_HUD_SCALE;
    /**
     * Screen the absolute coordinates above were measured on. The
     * coordinates are the single source of truth; this only says what
     * they are relative to, so they can be rescaled when the window
     * changes size.
     */
    private int hudRefWidth = -1;
    private int hudRefHeight = -1;
    private float hudLayoutWidth;
    private float hudLayoutHeight;

    public void setHudLayoutSize(float width, float height) {
        hudLayoutWidth = Float.isFinite(width) ? Math.max(0, width) : 0;
        hudLayoutHeight = Float.isFinite(height) ? Math.max(0, height) : 0;
    }

    public float getHudLayoutWidth() { return hudLayoutWidth; }
    public float getHudLayoutHeight() { return hudLayoutHeight; }

    public static ArmorHud getInstance() {
        return INSTANCE;
    }

    private ArmorHud() {
        super("armor_hud", "Armor", ModuleCategory.HUD, true, false);
        mainSection.setFullWidth(true);
        textShadow.setFullWidth(true);
        background.setFullWidth(true);
        backgroundPreset.setFullWidth(true);
        colorBrightness.setFullWidth(true);
        backgroundOpacity.setFullWidth(true);
        customBackgroundColor.setFullWidth(true);
        backgroundBlurRadius.setFullWidth(true);
        cornerRounding.setFullWidth(true);
        durabilityMode.setFullWidth(true);
        colorByDurability.setFullWidth(true);
        setup(mainSection, textShadow, background, colorSection, backgroundPreset, colorBrightness, backgroundOpacity,
                customBackgroundColor, backgroundBlurRadius,
                otherSection, cornerRounding, durabilityMode, colorByDurability);
    }

    @Override
    public String getDescription() {
        return "Shows armor and durability on HUD";
    }

    @Override
    public String getIcon() {
        return "armor_hud.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    public HudBuffer getHudBuffer() {
        return hudBuffer;
    }

    /**
     * Whether this HUD currently renders a live blur backdrop. Used by the
     * HUD batching to force unlimited refresh, since a throttled blur would
     * freeze the world behind it between refreshes.
     */
    public boolean hasActiveBackgroundBlur() {
        // Float comparison instead of getInt(): mirrors RectHudModule -
        // see that class's javadoc for why aligning with the renderer's
        // getValue() > 0.0f gate is required to avoid the imprinted-HUD
        // ghost.
        return background.isValue() && backgroundBlurRadius.getValue() > 0.0f;
    }

    public float getHudX() {
        resolveForCurrentScreen();
        return hudX;
    }

    public void setHudX(float hudX) {
        resolveForCurrentScreen();
        this.hudX = hudX;
        markResolvedForCurrentScreen();
    }

    public float getHudY() {
        resolveForCurrentScreen();
        return hudY;
    }

    public void setHudY(float hudY) {
        resolveForCurrentScreen();
        this.hudY = hudY;
        markResolvedForCurrentScreen();
    }

    public void resetHudTransform() {
        setHudLayoutSize(0, 0);
        this.hudX = DEFAULT_HUD_X;
        this.hudY = DEFAULT_HUD_Y;
        this.hudScale = DEFAULT_HUD_SCALE;
        markResolvedForCurrentScreen();
    }

    public float getHudScale() {
        return hudScale;
    }

    /**
     * Runtime scale used by the renderer. A displayed HUD scale of 1.0
     * corresponds to the former 2.0 visual size.
     */
    public float getRenderHudScale() {
        return hudScale * 2.0F;
    }

    public void setHudScale(float hudScale) {
        this.hudScale = Mth.clamp(hudScale, MIN_HUD_SCALE, RectHudModule.MAX_HUD_SCALE);
    }

    public float getMinHudScale() {
        return MIN_HUD_SCALE;
    }

    public float getMaxHudScale() {
        return RectHudModule.MAX_HUD_SCALE;
    }

    public String formatDurability(int remaining, int max) {
        if ("Percent".equalsIgnoreCase(durabilityMode.getSelected())) {
            int percent = max <= 0 ? 0 : Mth.clamp(Math.round((remaining * 100.0f) / max), 0, 100);
            return percent + "%";
        }
        return String.valueOf(remaining);
    }

    /**
     * Returns the colour the durability number should render in for
     * the given (remaining, max) pair. Returns {@code 0xFFFFFFFF}
     * when {@link #colorByDurability} is off so the caller can use
     * the result unconditionally as the text colour. The thresholds
     * are read on a 0..100 scale to match the user-supplied spec
     * verbatim.
     */
    public int colorForDurability(int remaining, int max) {
        if (!colorByDurability.isValue()) {
            return 0xFFFFFFFF;
        }
        if (max <= 0) {
            return 0xFFFFFFFF;
        }
        float ratio = (float) remaining / (float) max;
        if (ratio > 0.75F) {
            return 0xFF55FF55; // green
        }
        if (ratio > 0.25F) {
            return 0xFFFFAA00; // yellow
        }
        return 0xFFFF5555; // red
    }

    public int getResolvedBackgroundColor(net.minecraft.client.Minecraft client) {
        if (isVanillaPreset()) {
            return client.options.getBackgroundColor(0.5F);
        }
        if (isCustomColorPreset()) {
            return applyColorOptions(customBackgroundColor.getColor());
        }
        var palette = MenuPalettes.byName(backgroundPreset.getSelected());
        int presetColor = adjustBrightness(palette.chipActive(), colorBrightness.getValue() / 100.0f);
        int alpha = Mth.clamp(Math.round((backgroundOpacity.getValue() / 100.0f) * 255.0f), 0, 255);
        return (alpha << 24) | (presetColor & 0x00FFFFFF);
    }

    private boolean isVanillaPreset() {
        return "Vanilla".equalsIgnoreCase(backgroundPreset.getSelected());
    }

    private boolean isCustomColorPreset() {
        return "Custom Color".equalsIgnoreCase(backgroundPreset.getSelected());
    }

    private int applyColorOptions(int color) {
        int alpha = Mth.clamp(Math.round(((color >>> 24) & 0xFF) * (backgroundOpacity.getValue() / 100.0F)), 0, 255);
        return (alpha << 24) | (color & 0x00FFFFFF);
    }

    private static int adjustBrightness(int color, float multiplier) {
        int r = Mth.clamp(Math.round(((color >>> 16) & 0xFF) * multiplier), 0, 255);
        int g = Mth.clamp(Math.round(((color >>> 8) & 0xFF) * multiplier), 0, 255);
        int b = Mth.clamp(Math.round((color & 0xFF) * multiplier), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    public float getHudXRatio() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return 0.0f;
        }
        resolveForCurrentScreen();
        return Mth.clamp(hudX / Math.max(1.0f, client.getWindow().getScreenWidth()), 0.0f, 1.0f);
    }

    public float getHudYRatio() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return 0.0f;
        }
        resolveForCurrentScreen();
        return Mth.clamp(hudY / Math.max(1.0f, client.getWindow().getScreenHeight()), 0.0f, 1.0f);
    }

    public void setHudXRatio(float ratio) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        this.hudX = Mth.clamp(ratio, 0.0f, 1.0f)
                * Math.max(1, client.getWindow().getScreenWidth());
        markResolvedForCurrentScreen();
    }

    public void setHudYRatio(float ratio) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        this.hudY = Mth.clamp(ratio, 0.0f, 1.0f)
                * Math.max(1, client.getWindow().getScreenHeight());
        markResolvedForCurrentScreen();
    }

    /** Restores a position expressed as a fraction of the current GUI size. */
    public void setHudPositionRatio(float xRatio, float yRatio) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        this.hudX = Mth.clamp(xRatio, 0.0f, 1.0f)
                * Math.max(1, client.getWindow().getScreenWidth());
        this.hudY = Mth.clamp(yRatio, 0.0f, 1.0f)
                * Math.max(1, client.getWindow().getScreenHeight());
        markResolvedForCurrentScreen();
    }


    /**
     * Re-scales the position when the window has changed size since
     * these coordinates were set.
     *
     * <p>Single source of truth on purpose. An earlier version kept a
     * stored ratio field alongside the absolute coordinates; the two
     * could drift, and a stale ratio silently overwrote a correct
     * position. Here the absolute values are the truth and
     * {@code hudRefWidth/Height} only records which screen they were
     * measured on, so there is nothing to fall out of sync with.
     */
    private void resolveForCurrentScreen() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        int screenWidth = client.getWindow().getScreenWidth();
        int screenHeight = client.getWindow().getScreenHeight();
        if (screenWidth <= 0 || screenHeight <= 0) {
            return;
        }
        if (hudRefWidth <= 0 || hudRefHeight <= 0) {
            // No reference yet - treat the current coordinates as
            // belonging to this screen.
            hudRefWidth = screenWidth;
            hudRefHeight = screenHeight;
            return;
        }
        if (screenWidth == hudRefWidth && screenHeight == hudRefHeight) {
            return;
        }
        this.hudX = vorga.phazeclient.api.system.hud.HudPositionMath.rescale(hudX, hudRefWidth, screenWidth, hudLayoutWidth);
        this.hudY = vorga.phazeclient.api.system.hud.HudPositionMath.rescale(hudY, hudRefHeight, screenHeight, hudLayoutHeight);
        this.hudRefWidth = screenWidth;
        this.hudRefHeight = screenHeight;
    }


    /**
     * Restores a saved position together with the screen it was
     * measured on, in one step.
     *
     * <p>Setting x and y separately does not work: each setter first
     * rescales the current coordinates to the live screen, so the
     * second call would rescale the value the first one just wrote.
     * Applying both plus the reference atomically avoids that, and the
     * next read rescales once, correctly.
     */
    public void setHudPosition(float x, float y, int refWidth, int refHeight) {
        this.hudX = x;
        this.hudY = y;
        if (refWidth > 0 && refHeight > 0) {
            this.hudRefWidth = refWidth;
            this.hudRefHeight = refHeight;
        } else {
            markResolvedForCurrentScreen();
        }
    }

    /** Marks the current coordinates as belonging to the current screen. */
    private void markResolvedForCurrentScreen() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        this.hudRefWidth = client.getWindow().getScreenWidth();
        this.hudRefHeight = client.getWindow().getScreenHeight();
    }

    /** Screen size these coordinates were measured on; -1 = unknown. */
    public int getHudRefWidth() {
        return hudRefWidth;
    }

    public int getHudRefHeight() {
        return hudRefHeight;
    }

    public void setHudReference(int width, int height) {
        this.hudRefWidth = width;
        this.hudRefHeight = height;
    }
}
