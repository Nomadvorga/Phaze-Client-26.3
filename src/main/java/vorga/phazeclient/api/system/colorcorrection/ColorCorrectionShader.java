package vorga.phazeclient.api.system.colorcorrection;

import vorga.phazeclient.api.system.gfx.PhazePipelines;
import vorga.phazeclient.api.system.motionblur.PostEffectShader;
import vorga.phazeclient.implement.features.modules.other.ColorCorrection;

public class ColorCorrectionShader {
    private final ColorCorrection config;
    private final PostEffectShader shader;

    public ColorCorrectionShader(ColorCorrection config) {
        this.config = config;
        this.shader = new PostEffectShader(PhazePipelines.COLOR_CORRECTION, false);
    }

    /**
     * True when every parameter sits at the value that makes its stage in
     * color_correction.fsh an identity:
     * <ul>
     *   <li>{@code color += Brightness} with 0</li>
     *   <li>{@code (color - 0.5) * Contrast + 0.5} with 1</li>
     *   <li>{@code mix(lum, color, Saturation)} with 1</li>
     *   <li>vibrance scale {@code 1 + Vibrance * (1 - sat)} with 0</li>
     *   <li>{@code fract(hue + Hue)} with 0</li>
     *   <li>the temperature offsets with 0</li>
     *   <li>{@code pow(color, 1 / Gamma)} with 1</li>
     * </ul>
     */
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

        // Merely enabling the module used to cost a full-screen post-process
        // pass every frame - framebuffer bind, blit and a fragment shader over
        // every pixel - even with every slider still at its default, where the
        // shader provably outputs its input. Skipping it here is free in
        // output and gives the whole pass back.
        if (isIdentity()) return;

        // The parameter block of color_correction.fsh, in its declaration order.
        shader.render(new float[]{
                config.getBrightness(), config.getContrast(), config.getSaturation(), config.getHue(),
                config.getGamma(), config.getTemperature(), config.getVibrance()
        });
    }

    public void reload() {
        shader.reload();
    }
}
