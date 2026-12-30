package vorga.phazeclient.mixins;

import com.mojang.blaze3d.platform.NativeImage;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.overlay.HitColor;
import vorga.phazeclient.implement.hitcolor.OverlayReloadListener;

import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;

@Mixin(OverlayTexture.class)
public class OverlayTextureMixin implements OverlayReloadListener {
    @Shadow
    @Final
    private DynamicTexture texture;

    @Unique
    private static final int phaze$VANILLA_HURT_ARGB = -1291911168;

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

        if (argb == this.phaze$appliedArgb) {
            return;
        }

        phaze$writeHurtPixels(nativeImage, argb);
        this.texture.upload();

        this.phaze$appliedArgb = argb;
    }
    @Unique
    private static void phaze$writeHurtPixels(NativeImage image, int argb) {
        for (int y = 0; y < 8; y++) {
            for (int x = 0; x < 16; x++) {
                image.setPixel(x, y, argb);
            }
        }
    }
}
