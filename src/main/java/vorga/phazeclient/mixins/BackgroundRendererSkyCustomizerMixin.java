package vorga.phazeclient.mixins;

import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Vector4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;
import vorga.phazeclient.implement.features.modules.other.SkyCustomizer;

/**
 * Tints the fog colour vector filled in by
 * {@code FogRenderer.computeFogColor} so the horizon, the
 * framebuffer clear-colour, and the {@code RenderSystem.setShaderFog}
 * uniform pick up the configured sky tint.
 *
 * <h3>Why the fog hook is needed for shader packs</h3>
 * Modern shader packs (Complementary, BSL, Sildur's, Photon and
 * friends) draw the sky through their own {@code gbuffers_skybasic}
 * shader which procedurally scatters light from the sun direction
 * and ignores the vanilla {@code skyColor} uniform entirely. As a
 * result, tinting only the {@link ClientLevel#getSkyColor} accessor
 * never reaches the visible sky-dome under those packs - the
 * scattering shader rebuilds the colour from physics.
 *
 * <p>The {@code fogColor} uniform, on the other hand, is captured by
 * Iris via its {@code MixinFogRenderer} hook into
 * {@code FogRenderer.setupFog} and consumed by basically every
 * shader pack to drive the horizon haze and the atmospheric
 * distance-fade. By tinting the vanilla {@code Vector4f} returned
 * <em>before</em> Iris reads it, the horizon and distance-fog
 * colour follow our tint even under shader packs that completely
 * replace the sky-dome shader.
 *
 * <h3>Vanilla / no-shader path</h3>
 * Without Iris, this same vector flows into:
 * <ul>
 *   <li>{@code RenderSystem.clearColor(...)} - the framebuffer
 *       clear colour, which paints the part of the sky behind the
 *       sky-dome geometry.</li>
 *   <li>{@code BackgroundRenderer.applyFog} which produces the
 *       {@code Fog} uniform consumed by the world shader for
 *       distance fog.</li>
 * </ul>
 * Combined with the {@link ClientWorldSkyCustomizerMixin} sky-color
 * tint, no-shader users get a fully consistent recolour: dome +
 * horizon + fog all on the same hue.
 *
 * <h3>Submersion and visual-effect skip</h3>
 * Vanilla picks dedicated colours when the camera is in water /
 * lava / powder snow and when the entity has Blindness / Darkness;
 * those signals are recognisable to players (cyan = water, orange
 * = lava, off-white = powder snow, dim grey = blindness) and would
 * be confusing if overridden by a sky tint, so we leave them
 * alone.
 */
@Mixin(value = FogRenderer.class, priority = 900)
public abstract class BackgroundRendererSkyCustomizerMixin {

    @Inject(method = "computeFogColor", at = @At("TAIL"))
    private void phaze$tintFogColor(Camera camera, float tickDelta, ClientLevel world,
                                    int viewDistance, float skyDarkness, Vector4f vanilla, CallbackInfo ci) {
        SkyCustomizer module = SkyCustomizer.getInstance();
        boolean customize = module != null && module.isEnabled();
        if (vanilla == null || (!customize && !WorldColorCorrectionController.isTargetActive(
                WorldColorCorrectionController.Target.SKY))) {
            return;
        }
        if (camera != null) {
            switch (camera.getFluidInCamera()) {
                case WATER:
                case LAVA:
                case POWDER_SNOW:
                    return;
                default:
                    break;
            }
            if (camera.entity() instanceof LivingEntity living
                    && (living.hasEffect(MobEffects.BLINDNESS)
                    || living.hasEffect(MobEffects.DARKNESS))) {
                return;
            }
        }

        int r = clamp255(Math.round(vanilla.x * 255.0F));
        int g = clamp255(Math.round(vanilla.y * 255.0F));
        int b = clamp255(Math.round(vanilla.z * 255.0F));
        int incoming = 0xFF000000 | (r << 16) | (g << 8) | b;

        int working = incoming;
        if (customize) {
            float brightness = world != null ? SkyCustomizer.skyBrightness(tickDelta) : 0.5F;
            working = module.applyToSky(incoming, brightness);
        }

        int corrected = WorldColorCorrectionController.applyToArgb(
                WorldColorCorrectionController.Target.SKY,
                ((clamp255(Math.round(vanilla.w * 255.0F)) & 0xFF) << 24) | (working & 0x00FFFFFF)
        );

        vanilla.x = ((corrected >> 16) & 0xFF) / 255.0F;
        vanilla.y = ((corrected >> 8) & 0xFF) / 255.0F;
        vanilla.z = (corrected & 0xFF) / 255.0F;
        vanilla.w = ((corrected >> 24) & 0xFF) / 255.0F;
    }

    private static int clamp255(int v) {
        if (v < 0) return 0;
        if (v > 255) return 255;
        return v;
    }
}
