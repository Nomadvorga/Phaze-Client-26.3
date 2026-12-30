package vorga.phazeclient.api.system.font.msdf;

import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;

public final class MsdfBatch {
    private static boolean enabled = true;
    private static boolean flushing;

    private MsdfBatch() {
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(boolean value) {
        if (enabled && !value) BatchedRectangle.flushIfBatching();
        enabled = value;
    }

    public static boolean canDefer() {
        return enabled && !flushing && !GuiBatch.isFlushing() && BatchedRectangle.isBatching();
    }

    static GuiBatch.Run begin(GpuTextureView texture, GpuSampler sampler, float range, float thickness, float smoothness,
                              float fadeLeft, float fadeRight, float fadeWidth,
                              float fadeLeftStrength, float fadeRightStrength) {
        return GuiBatch.msdf(texture, sampler, range, thickness, smoothness,
                fadeLeft, fadeRight, fadeWidth, fadeLeftStrength, fadeRightStrength);
    }

    public static GuiBatch.Run beginIcon(GpuTextureView texture, GpuSampler sampler, float range, float thickness, float smoothness) {
        return GuiBatch.msdf(texture, sampler, range, thickness, smoothness, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F);
    }
    static GuiBatch.Run begin(com.mojang.renderpearl.api.textures.GpuTextureView texture, com.mojang.renderpearl.api.textures.GpuSampler sampler,float range,float thickness,float smoothness,MsdfRenderer.TextEffects effects,float textX) {
        return GuiBatch.msdf(texture, sampler,range,thickness,smoothness,effects,textX);
    }
    public static void flush() {
        if(flushing) return;
        flushing=true;
        try { GuiBatch.flushMsdf(); } finally {flushing=false;}
    }
    public static void discard() { GuiBatch.discardMsdf(); }
    public static void cleanup() { discard(); }

}
