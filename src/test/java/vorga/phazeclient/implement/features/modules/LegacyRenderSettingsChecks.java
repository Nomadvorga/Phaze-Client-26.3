package vorga.phazeclient.implement.features.modules;

import vorga.phazeclient.implement.features.modules.hud.ScoreboardHud;
import vorga.phazeclient.implement.features.modules.other.AspectRatio;
import vorga.phazeclient.implement.features.modules.other.NoRender;

import java.util.List;

/** Standalone checks for legacy profile values and precipitation settings. */
public final class LegacyRenderSettingsChecks {
    public static void main(String[] args) {
        AspectRatio aspect = AspectRatio.getInstance();
        List<String> presets = List.of("4:3", "5:4", "1:1", "3:2", "16:10", "16:9", "21:9", "32:9");
        check(aspect.preset.getList().equals(presets), "preset choices");
        aspect.usePreset.setValue(true);
        float fallback = 16f / 9f;
        check(aspect.getRatio() == fallback, "default preset");
        float[] ratios = {4f / 3f, 1.25f, 1f, 1.5f, 1.6f, fallback, 21f / 9f, 32f / 9f};
        for (int i = 0; i < ratios.length; i++) {
            aspect.preset.setSelected(presets.get(i));
            check(aspect.getRatio() == ratios[i], presets.get(i));
        }
        aspect.preset.setSelected("12.5 : 2.5");
        check(aspect.getRatio() == 5f, "fractional profile ratio");
        for (String invalid : new String[]{null, "0:1", "1:0", "-1:2", "1:2:3", "invalid"}) {
            aspect.preset.setSelected(invalid);
            check(aspect.getRatio() == fallback, "invalid ratio " + invalid);
        }
        aspect.usePreset.setValue(false);
        aspect.factor.setValue(1.25f);
        check(aspect.getRatio() == 1.25f, "manual ratio");

        NoRender render = NoRender.getInstance();
        render.particleTypes.selected("Hit Particles");
        render.particles.setValue(true);
        check(!render.shouldHidePrecipitation(), "disabled module");
        render.setStateSilent(true);
        check(render.shouldHidePrecipitation(), "Particles alone");
        render.particles.setValue(false);
        check(!render.shouldHidePrecipitation(), "unrelated particles");
        render.particleTypes.selected("Rain");
        check(render.shouldHidePrecipitation(), "Rain alone");

        ScoreboardHud hud = ScoreboardHud.getInstance();
        check(!hud.isPositionInitialized(), "fresh scoreboard");
        check(!hud.settings().contains(hud.showBrackets), "no scoreboard brackets");
        hud.setHudPosition(0, 0, 1920, 1080);
        hud.restorePositionMode(null);
        hud.layoutSidebar(110, 11, 540, 1920, 2);
        check(hud.getHudX() == 1698 && hud.getHudY() == 388, "legacy origin uses vanilla sidebar");
        hud.layoutSidebar(120, 8, 540, 1920, 2);
        check(hud.getHudX() == 1678 && hud.getHudY() == 424, "sidebar follows changing rows");
        hud.setHudPosition(0, 0, 1920, 1080);
        hud.restorePositionMode(false);
        hud.layoutSidebar(110, 11, 540, 1920, 2);
        check(hud.getHudX() == 0 && hud.getHudY() == 0, "explicit manual origin preserved");
        hud.setHudPositionRatio(0.25f, 0.75f);
        check(hud.isPositionInitialized(), "legacy ratio pair");
        hud.resetHudTransform();
        check(!hud.isPositionInitialized(), "reset scoreboard");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
