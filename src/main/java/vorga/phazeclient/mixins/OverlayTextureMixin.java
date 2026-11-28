package vorga.phazeclient.mixins;

import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.HitColor;
import vorga.phazeclient.implement.hitcolor.OverlayReloadListener;

import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;

@Mixin(OverlayTexture.class)
public class OverlayTextureMixin implements OverlayReloadListener {
    @Shadow
    @Final
    private DynamicTexture texture;

    /** Vanilla hurt overlay color, as written by the OverlayTexture ctor. */
    @Unique
    private static final int phaze$VANILLA_HURT_ARGB = -1291911168;

    /**
     * ARGB currently written into the texture, or {@link Integer#MIN_VALUE}
     * when nothing has been written yet.
     *
     * <p>The overlay only ever holds one flat color, so a repeated
     * {@code setColor()} with an unchanged color is pure waste. Caching it
     * turns the redundant calls into a single int compare instead of a
     * full 16x16 texture upload.
     */
    @Unique
    private int phaze$appliedArgb = Integer.MIN_VALUE;

    @Inject(
        method = {"<init>"},
        at = {@At("TAIL")}
    )
    private void onInit(CallbackInfo ci) {
        this.setColor();
        OverlayReloadListener.registerOverlay(this);
    }

    @Unique
    private static int getColorInt(int red, int green, int blue, int alpha) {
        alpha = 255 - alpha;
        return alpha << 24 | red << 16 | green << 8 | blue;
    }

    public void setColor() {
        NativeImage nativeImage = this.texture.getPixels();
        if (nativeImage == null) {
            return;
        }

        HitColor module = HitColor.getInstance();
        int argb;
        if (module.isEnabled() && module.customHitcolor.isValue()) {
            int hitColor = module.getHitColor();
            int red = (hitColor >> 16) & 0xFF;
            int green = (hitColor >> 8) & 0xFF;
            int blue = hitColor & 0xFF;
            int alpha = (hitColor >> 24) & 0xFF;
            argb = getColorInt(red, green, blue, alpha);
        } else {
            argb = phaze$VANILLA_HURT_ARGB;
        }

        // Nothing changed since the last upload - skip the whole rebuild.
        // This is what makes the call from the entity render path cheap.
        if (argb == this.phaze$appliedArgb) {
            return;
        }

        // Rows 0..7 are the "hurt" half of the overlay; rows 8..15 stay untouched.
        for (int i = 0; i < 8; ++i) {
            for (int j = 0; j < 16; ++j) {
                nativeImage.setPixel(j, i, argb);
            }
        }
        this.texture.upload();

        this.phaze$appliedArgb = argb;
    }
}
