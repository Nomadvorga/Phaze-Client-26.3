package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;

/** Textures the mod builds from images at run time. */
public final class PhazeTextures {
    private PhazeTextures() {
    }

    /** A texture owning {@code image}, sampled without smoothing and repeating at its edges. */
    public static DynamicTexture dynamic(String label, NativeImage image) {
        return dynamic(label, image, false, false);
    }

    /**
     * A texture owning {@code image}. A registered texture is sampled the way it asks to be, so smoothing and
     * edge clamping are properties of the texture itself.
     */
    public static DynamicTexture dynamic(String label, NativeImage image, boolean linear, boolean clamp) {
        FilterMode filter = linear ? FilterMode.LINEAR : FilterMode.NEAREST;
        return new DynamicTexture(() -> label, image) {
            {
                this.sampler = clamp ? RenderSystem.getSamplerCache().getClampToEdge(filter)
                        : RenderSystem.getSamplerCache().getRepeat(filter);
            }
        };
    }

    /**
     * A cube map built from six {@code faces} in the order of vanilla's {@code panorama_0..5} files. The images
     * are copied, the caller keeps and closes them. Faces that differ in size are scaled to the first one.
     */
    public static AbstractTexture cubeMap(String label, NativeImage[] faces) {
        return new CubeFaces(label, faces);
    }

    private static final class CubeFaces extends AbstractTexture {
        /** The file index stored in each cube layer, as {@code CubeMapTexture} lays them out. */
        private static final int[] LAYER_FACES = {1, 3, 5, 4, 0, 2};

        private CubeFaces(String label, NativeImage[] faces) {
            int width = faces[0].getWidth();
            int height = faces[0].getHeight();
            try (NativeImage stacked = new NativeImage(width, height * 6, false)) {
                for (int layer = 0; layer < 6; layer++) {
                    NativeImage face = faces[LAYER_FACES[layer]];
                    if (face.getWidth() == width && face.getHeight() == height) {
                        face.copyRect(stacked, 0, 0, 0, layer * height, width, height, false, true);
                    } else {
                        try (NativeImage scaled = new NativeImage(width, height, false)) {
                            face.resizeSubRectTo(0, 0, face.getWidth(), face.getHeight(), scaled);
                            scaled.copyRect(stacked, 0, 0, 0, layer * height, width, height, false, true);
                        }
                    }
                }
                GpuDevice device = RenderSystem.getDevice();
                this.texture = device.createTexture(() -> label, GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING
                        | GpuTexture.USAGE_CUBEMAP_COMPATIBLE, GpuFormat.RGBA8_UNORM, width, height, 6, 1);
                this.textureView = device.createTextureView(this.texture);
                this.sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
                GpuBufferSlice staging = device.createCommandEncoder().transientMemory()
                        .uploadStaging(stacked.getPixelBytes(), 1L, GpuBuffer.USAGE_COPY_SRC);
                for (int layer = 0; layer < 6; layer++) {
                    device.createCommandEncoder().copyBufferToTexture(staging, 0, height * layer, stacked.getWidth(),
                            stacked.getHeight(), this.texture, 0, 0, width, height, 0, layer);
                }
            }
        }
    }
}
