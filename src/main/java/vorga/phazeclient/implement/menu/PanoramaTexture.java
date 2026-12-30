package vorga.phazeclient.implement.menu;

import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.GpuFormat;
import net.minecraft.client.renderer.texture.AbstractTexture;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;

final class PanoramaTexture extends AbstractTexture {
    private PanoramaTexture(Identifier id, NativeImage image) {
        try {
            GpuDevice device = RenderSystem.getDevice();
            this.texture = device.createTexture(id::toString,
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                    GpuFormat.RGBA8_UNORM, image.getWidth(), image.getHeight(), 1, 1);
            this.textureView = device.createTextureView(this.texture);
            this.sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST);
            device.createCommandEncoder().writeToTexture(this.texture, image);
        } catch (Throwable failure) {
            close();
            throw failure;
        }
    }

    boolean isUploaded() {
        return texture != null && !texture.isClosed();
    }

    static PanoramaTexture upload(Identifier id, NativeImage image) {
        try (image) {
            return uploadBorrowed(id, image);
        }
    }

    /** PanoramaJobs owns these pixels until its release callback, including a skipped or failed upload. */
    static PanoramaTexture uploadBorrowed(Identifier id, NativeImage image) {
        RenderSystem.assertOnRenderThread();
        return new PanoramaTexture(id, image);
    }
}
