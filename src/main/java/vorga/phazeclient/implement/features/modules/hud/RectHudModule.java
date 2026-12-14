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
import vorga.phazeclient.api.system.hud.HudPositionMath;
import vorga.phazeclient.implement.menu.MenuPalettes;

public abstract class RectHudModule extends Module {
    private static final float DEFAULT_HUD_X = 22.0f;
    private static final float DEFAULT_HUD_Y = 22.0f;
    private static final float DEFAULT_HUD_SCALE = 1.0f;
    private static final float MIN_HUD_SCALE = 0.5f;
    public static final float MAX_HUD_SCALE = 3.0f;
    private final float defaultHudX;
    private final float defaultHudY;
    private final float defaultHudScale;

    public final SectionSetting mainSection = new SectionSetting("General");
    public final BooleanSetting textShadow = new BooleanSetting("Text Shadow", "Draw text with vanilla shadow").setValue(true);
    public final BooleanSetting background = new BooleanSetting("Background", "Draw scoreboard-style background").setValue(true);
    public final BooleanSetting showBrackets = new BooleanSetting("Show Brackets", "Show brackets around text when background is disabled").setValue(false).visible(() -> !background.isValue());
    public final SelectSetting backgroundPreset = createBackgroundPreset(background);

    static SelectSetting createBackgroundPreset(BooleanSetting background) {
        return new SelectSetting("Background Preset", "Choose preset background style") {
            @Override
            public void setSelected(String value) {
                // Profiles may refer to a retired background preset.
                super.setSelected(getList().contains(value) ? value : getDefaultSelected());
            }
        }
            .value(
                    "Vanilla",
                    "Lunar Blue",
                    "Mocha Gold",
                    "Rose Quartz",
                    "Emerald Frost",
                    "Arctic Mint",
                    "Crimson Silk",
                    "Solar Ember",
                    "Midnight Bloom",
                    "Desert Mirage",
                    "Sapphire Steel",
                    "Velvet Plum",
                    "Frosted Peach",
                    "Moss Smoke",
                    "Polar Night",
                    "Snow",
                    "Obsidian",
                    "Nebula",
                    "Coral",
                    "Jade",
                    "Sunset",
                    "Violet",
                    "Ocean",
                    "Custom Color"
            )
            .selected("Vanilla")
            .visible(() -> background.isValue());
    }
    public final ValueSetting colorBrightness = new ValueSetting("Color Brightness", "Adjust main color brightness")
            .range(0, 200)
            .setValue(100)
            .visible(() -> background.isValue() && !isVanillaPreset() && !isCustomColorPreset());
    public final ValueSetting backgroundOpacity = new ValueSetting("Background Opacity", "Custom background opacity")
            .range(0, 100)
            .setValue(50)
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
    // The Color Settings divider is meaningful only when at least one
    // of its children is visible, and every child is gated by
    // {@code background.isValue()}. So when Background is off the whole
    // section collapses, otherwise we'd render an empty header floating
    // above nothing.
    public final SectionSetting colorSection = new SectionSetting("Color Settings")
            .visible(() -> background.isValue());
    public final SectionSetting otherSection = new SectionSetting("Other");
    public final ValueSetting cornerRounding = new ValueSetting("Corner Rounding", "Round this HUD background's corners")
            .range(0.0F, 10.0F)
            .step(0.5F)
            .setValue(0.0F)
            .visible(() -> background.isValue());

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

    protected boolean usesGuiCoordinates() { return false; }

    private int screenWidth(Minecraft client) {
        return usesGuiCoordinates() ? client.getWindow().getGuiScaledWidth() : client.getWindow().getScreenWidth();
    }

    private int screenHeight(Minecraft client) {
        return usesGuiCoordinates() ? client.getWindow().getGuiScaledHeight() : client.getWindow().getScreenHeight();
    }

    public void setHudLayoutSize(float width, float height) {
        hudLayoutWidth = Float.isFinite(width) ? Math.max(0, width) : 0;
        hudLayoutHeight = Float.isFinite(height) ? Math.max(0, height) : 0;
    }

    public float getHudLayoutWidth() { return hudLayoutWidth; }
    public float getHudLayoutHeight() { return hudLayoutHeight; }

    protected RectHudModule(String name, String visibleName) {
        this(name, visibleName, DEFAULT_HUD_X, DEFAULT_HUD_Y, DEFAULT_HUD_SCALE);
    }

    protected RectHudModule(String name, String visibleName, float defaultHudX, float defaultHudY, float defaultHudScale) {
        this(name, visibleName, ModuleCategory.HUD, defaultHudX, defaultHudY, defaultHudScale);
    }

    /**
     * Category-customisable variant of the standard {@code RectHudModule}
     * constructor. Modules that want to inherit the full drag / resize /
     * background / blur pipeline but show up in a non-HUD tab of the
     * client menu (e.g. {@code OTHER}) should call this overload and pass
     * the desired {@link ModuleCategory}. All other behaviour matches the
     * 5-arg constructor exactly - the shared body is delegated, so any
     * future change to the inherited setting wiring only needs to be
     * applied here.
     */
    protected RectHudModule(String name, String visibleName, ModuleCategory category, float defaultHudX, float defaultHudY, float defaultHudScale) {
        super(name, visibleName, category, true, false);
        this.defaultHudX = defaultHudX;
        this.defaultHudY = defaultHudY;
        this.defaultHudScale = defaultHudScale;
        this.hudX = defaultHudX;
        this.hudY = defaultHudY;
        this.hudScale = defaultHudScale;
        mainSection.setFullWidth(true);
        textShadow.setFullWidth(true);
        background.setFullWidth(true);
        showBrackets.setFullWidth(true);
        backgroundPreset.setFullWidth(true);
        colorBrightness.setFullWidth(true);
        backgroundOpacity.setFullWidth(true);
        customBackgroundColor.setFullWidth(true);
        backgroundBlurRadius.setFullWidth(true);
        otherSection.setFullWidth(true);
        cornerRounding.setFullWidth(true);
        setup(mainSection, textShadow, background, showBrackets, colorSection, backgroundPreset, colorBrightness, backgroundOpacity,
                customBackgroundColor, backgroundBlurRadius,
                otherSection, cornerRounding);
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

    public float getHudScale() {
        return hudScale;
    }

    /**
     * Runtime scale used by the renderer. HUD scale 1.0 is the new visual
     * baseline and intentionally matches the old 2.0 size, while configs
     * and the editor continue to store and display the intuitive 1.0 value.
     */
    public float getRenderHudScale() {
        return hudScale * 2.0F;
    }

    public void setHudScale(float hudScale) {
        this.hudScale = Mth.clamp(hudScale, getMinHudScale(), getMaxHudScale());
    }

    public float getMinHudScale() {
        return MIN_HUD_SCALE;
    }

    public final float getMaxHudScale() {
        return MAX_HUD_SCALE;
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
        // Float comparison instead of getInt(): the renderRectHud blur
        // gate uses backgroundBlurRadius.getValue() > 0.0f, and the two
        // paths MUST agree on whether a HUD is blur-active. A truncated
        // getInt() would round 0 < r < 1 down to 0 and falsely report
        // "no blur" here while the renderer still spawns the blur pass
        // - which would then land the HUD in BOTH the cached FBO (Pass 1
        // thinks no blur) AND the live blur pass (Pass 2 still draws),
        // producing the imprinted-HUD ghost.
        return background.isValue() && backgroundBlurRadius.getValue() > 0.0f;
    }

    public void resetHudTransform() {
        setHudLayoutSize(0, 0);
        this.hudX = defaultHudX;
        this.hudY = defaultHudY;
        this.hudScale = defaultHudScale;
        markResolvedForCurrentScreen();
    }

    public float getHudXRatio() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return 0.0f;
        }
        resolveForCurrentScreen();
        return Mth.clamp(hudX / Math.max(1.0f, screenWidth(client)), 0.0f, 1.0f);
    }

    public float getHudYRatio() {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return 0.0f;
        }
        resolveForCurrentScreen();
        return Mth.clamp(hudY / Math.max(1.0f, screenHeight(client)), 0.0f, 1.0f);
    }

    public void setHudXRatio(float ratio) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        this.hudX = Mth.clamp(ratio, 0.0f, 1.0f)
                * Math.max(1, screenWidth(client));
        markResolvedForCurrentScreen();
    }

    public void setHudYRatio(float ratio) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        this.hudY = Mth.clamp(ratio, 0.0f, 1.0f)
                * Math.max(1, screenHeight(client));
        markResolvedForCurrentScreen();
    }

    /** Restores a position expressed as a fraction of the current GUI size. */
    public void setHudPositionRatio(float xRatio, float yRatio) {
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.getWindow() == null) {
            return;
        }
        this.hudX = Mth.clamp(xRatio, 0.0f, 1.0f)
                * Math.max(1, screenWidth(client));
        this.hudY = Mth.clamp(yRatio, 0.0f, 1.0f)
                * Math.max(1, screenHeight(client));
        markResolvedForCurrentScreen();
    }

    public int getResolvedBackgroundColor(Minecraft client) {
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

    protected boolean isVanillaPreset() {
        return "Vanilla".equalsIgnoreCase(backgroundPreset.getSelected());
    }

    public boolean isCustomColorPreset() {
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
        int screenWidth = screenWidth(client);
        int screenHeight = screenHeight(client);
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
        this.hudX = HudPositionMath.rescale(hudX, hudRefWidth, screenWidth, hudLayoutWidth);
        this.hudY = HudPositionMath.rescale(hudY, hudRefHeight, screenHeight, hudLayoutHeight);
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
        this.hudRefWidth = screenWidth(client);
        this.hudRefHeight = screenHeight(client);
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
