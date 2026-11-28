package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jetbrains.annotations.Nullable;

/**
 * Attachments and matrices a mod draw renders with.
 *
 * @param depth             null when the target has no depth attachment
 * @param dynamicTransforms the {@code DynamicTransforms} block (model-view matrix) for this target
 * @param projection        the {@code Projection} block, or null for the one bound in {@code RenderSystem}
 */
public record PhazeTarget(GpuTextureView color, @Nullable GpuTextureView depth, GpuBufferSlice dynamicTransforms,
                          @Nullable GpuBufferSlice projection) {
    public int width() {
        return color.getWidth(0);
    }

    public int height() {
        return color.getHeight(0);
    }
}
