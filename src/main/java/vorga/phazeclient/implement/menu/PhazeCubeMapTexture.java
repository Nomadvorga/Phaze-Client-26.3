package vorga.phazeclient.implement.menu;

import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.GpuFormat;
import net.minecraft.client.renderer.texture.AbstractTexture;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.resources.Identifier;

final class PhazeCubeMapTexture extends AbstractTexture {

    private static final int[] FACE_TO_PANORAMA = {1, 3, 5, 4, 0, 2};

    PhazeCubeMapTexture(Identifier id, PanoramaFaces faces) {
        RenderSystem.assertOnRenderThread();
        int size = faces.size();

        GpuDevice device = RenderSystem.getDevice();

        try {
            this.texture = device.createTexture(
                    id::toString,
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_CUBEMAP_COMPATIBLE,
                    GpuFormat.RGBA8_UNORM,
                    size,
                    size,
                    6,
                    1
            );
            this.textureView = device.createTextureView(this.texture);

            this.sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
            // PanoramaFaces already normalizes orientation on the worker. Stage all six
            // borrowed faces once, then upload each layer without retaining their pixels.
            try (NativeImage stacked = new NativeImage(size, size * 6, false)) {
                for (int face = 0; face < 6; face++) {
                    faces.face(FACE_TO_PANORAMA[face]).copyRect(stacked, 0, 0, 0, face * size,
                            size, size, false, false);
                }
                CommandEncoder encoder = device.createCommandEncoder();
                var staging = encoder.transientMemory().uploadStaging(stacked.getPixelBytes(), 1L, GpuBuffer.USAGE_COPY_SRC);
                for (int face = 0; face < 6; face++) {
                    encoder.copyBufferToTexture(staging, 0, size * face, size, size * 6,
                            this.texture, 0, 0, size, size, 0, face);
                }
            }
        } catch (RuntimeException | Error t) {
            close();
            throw t;
        }
    }

    boolean isUploaded() {
        return this.texture != null && !this.texture.isClosed();
    }
}
