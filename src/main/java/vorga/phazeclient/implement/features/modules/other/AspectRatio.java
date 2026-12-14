package vorga.phazeclient.implement.features.modules.other;

import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;

import java.util.regex.Pattern;

/**
 * Aspect Ratio override. Forces the world projection matrix to use a
 * custom width/height ratio instead of the actual window's, so the user
 * can stretch / squeeze the field of view independently of monitor
 * shape (cinematic 21:9 on a 16:9 panel, "old Minecraft" 4:3 look,
 * arbitrary squish via the manual factor, etc.).
 *
 * <p>Two operating modes selected by {@link #usePreset}:
 * <ul>
 *   <li>{@code usePreset = true} - {@link #preset} picks a width:height ratio. The
 *       preset slider is hidden when this mode is off.</li>
 *   <li>{@code usePreset = false} - {@link #factor} is the raw aspect
 *       ratio applied directly. {@code 1.0} = perfect square, values
 *       above stretch horizontally, below squeeze. The manual slider
 *       is hidden when preset mode is on.</li>
 * </ul>
 *
 * <p>Logic mirrors the upstream {@code padej.soup.other.AspectRatio}
 * port. The projection overrides live in
 * {@link vorga.phazeclient.mixins.CameraMixin} (world and culling) and
 * {@link vorga.phazeclient.mixins.GameRendererMixin} (held item), which
 * call {@link #getRatio()} when those projections are set up.
 */
public final class AspectRatio extends Module {
    private static final Pattern PRESET_RATIO = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*:\\s*(\\d+(?:\\.\\d+)?)");
    private static final float FALLBACK_RATIO = 16.0F / 9.0F;
    private static final AspectRatio INSTANCE = new AspectRatio();
    private String cachedPreset;
    private float cachedRatio = FALLBACK_RATIO;

    public final vorga.phazeclient.api.feature.module.setting.implement.SectionSetting generalSection =
            new vorga.phazeclient.api.feature.module.setting.implement.SectionSetting("General");

    public final BooleanSetting usePreset = new BooleanSetting(
            "Use Preset",
            "Pick from a list of common aspect ratios instead of a free-form factor"
    ).setValue(false);

    public final SelectSetting preset = new SelectSetting(
            "Aspect Preset",
            "Common cinematic / vanilla aspect ratios"
    ).value("4:3", "5:4", "1:1", "3:2", "16:10", "16:9", "21:9", "32:9").selected("16:9");

    public final ValueSetting factor = new ValueSetting(
            "Aspect Factor",
            "Manual aspect ratio; 1.0 = square, >1 stretches horizontally, <1 squeezes."
    ).range(0.5F, 4.0F).step(0.01F).setValue(1.0F);

    private AspectRatio() {
        super("aspect_ratio", "Aspect Ratio", ModuleCategory.OTHER);

        usePreset.setFullWidth(true);
        preset.setFullWidth(true);
        preset.setVisible(usePreset::isValue);
        factor.setFullWidth(true);
        factor.setVisible(() -> !usePreset.isValue());

        setup(generalSection, usePreset, preset, factor);
    }

    public static AspectRatio getInstance() {
        return INSTANCE;
    }

    /**
     * Resolves the currently-configured aspect ratio. When
     * {@link #usePreset} is on, decodes the {@link #preset} string into
     * a width/height ratio; otherwise returns the raw {@link #factor}
     * slider value. Default fall-through is {@code 16:9} so an unknown
     * preset string can never blank the world out.
     */
    public float getRatio() {
        if (!usePreset.isValue()) {
            return factor.getValue();
        }
        String selected = preset.getSelected();
        if (!java.util.Objects.equals(selected, cachedPreset)) {
            cachedRatio = parsePresetRatio(selected);
            cachedPreset = selected;
        }
        return cachedRatio;
    }

    private static float parsePresetRatio(String preset) {
        if (preset == null) return FALLBACK_RATIO;
        var matcher = PRESET_RATIO.matcher(preset);
        if (!matcher.matches()) return FALLBACK_RATIO;
        float ratio = Float.parseFloat(matcher.group(1)) / Float.parseFloat(matcher.group(2));
        return Float.isFinite(ratio) && ratio > 0.0F ? ratio : FALLBACK_RATIO;
    }

    @Override
    public String getDescription() {
        return "Override the world projection's aspect ratio with a preset or manual factor";
    }

    @Override
    public String getIcon() {
        return "aspect_ratio.png";
    }

    @Override
    public float getIconSize() {
        return 27.4F;
    }

    @Override
    public float getIconOffsetY() {
        return -2.0F;
    }
}
