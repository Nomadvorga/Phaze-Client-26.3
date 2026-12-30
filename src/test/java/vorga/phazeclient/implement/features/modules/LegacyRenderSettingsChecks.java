package vorga.phazeclient.implement.features.modules;

import vorga.phazeclient.implement.features.modules.hud.ScoreboardHud;
import vorga.phazeclient.implement.features.modules.graphics.AspectRatio;
import vorga.phazeclient.implement.features.modules.graphics.NoRender;

import java.util.List;

public final class LegacyRenderSettingsChecks {
    public static void main(String[] args) throws ReflectiveOperationException {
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
        aspect.preset.restoreSelection("12.5 : 2.5");
        check(parsePreset(aspect.preset.getSerializedSelection()) == 5f, "fractional profile ratio");
        check(aspect.getRatio() == fallback, "unavailable fixed choice uses the source default without destroying serialized profile data");
        for (String invalid : new String[]{null, "0:1", "1:0", "-1:2", "1:2:3", "invalid"}) {
            aspect.preset.setSelected(invalid);
            check(parsePreset(invalid) == fallback, "invalid ratio " + invalid);
            check(aspect.getRatio() == fallback, "invalid fixed choice resolves to default " + invalid);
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
        hud.layoutSidebar(112, 109, 1920, 1080, 2);
        check(hud.getHudX() == 1696 && hud.getHudY() == 431, "legacy automatic origin uses v1.31 right aligned centred sidebar");
        hud.layoutSidebar(122, 82, 1920, 1080, 2);
        check(hud.getHudX() == 1676 && hud.getHudY() == 458, "sidebar follows changing rows");
        hud.setHudPosition(0, 0, 1920, 1080);
        hud.restorePositionMode(false);
        hud.layoutSidebar(112, 109, 1920, 1080, 2);
        check(hud.getHudX() == 0 && hud.getHudY() == 0, "explicit manual origin preserved");
        hud.setHudPositionRatio(0.25f, 0.75f);
        check(hud.isPositionInitialized(), "legacy ratio pair");
        hud.resetHudTransform();
        check(!hud.isPositionInitialized(), "reset scoreboard");
    }

    private static float parsePreset(String value) throws ReflectiveOperationException {
        var parser=AspectRatio.class.getDeclaredMethod("parsePresetRatio",String.class);
        parser.setAccessible(true);
        return (float)parser.invoke(null,value);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
