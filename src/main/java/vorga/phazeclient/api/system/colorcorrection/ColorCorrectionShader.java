package vorga.phazeclient.api.system.colorcorrection;

import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.motionblur.PostEffectShader;
import vorga.phazeclient.implement.features.modules.graphics.ColorCorrection;

public class ColorCorrectionShader {
    private final ColorCorrection config;
    private final PostEffectShader shader;

    public ColorCorrectionShader(ColorCorrection config) {
        this.config = config;
        this.shader = new PostEffectShader(PhazePipelines.COLOR_CORRECTION, false);
    }

    private boolean isIdentity() {
        return config.getBrightness() == 0.0F
                && config.getContrast() == 1.0F
                && config.getSaturation() == 1.0F
                && config.getHue() == 0.0F
                && config.getGamma() == 1.0F
                && config.getTemperature() == 0.0F
                && config.getVibrance() == 0.0F;
    }

    public void apply() {
        if (!config.isEnabled()) return;

        if (isIdentity()) return;

        shader.render(new float[]{
                config.getBrightness(), config.getContrast(), config.getSaturation(), config.getHue(),
                config.getGamma(), config.getTemperature(), config.getVibrance()
        });
    }

    public void reload() {
        shader.reload();
    }
}
