package vorga.phazeclient.api.system.gfx;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jetbrains.annotations.Nullable;

public record PhazeTarget(GpuTextureView color, @Nullable GpuTextureView depth, GpuBufferSlice dynamicTransforms,
                          @Nullable GpuBufferSlice projection) {
    public int width() {
        return color.getWidth(0);
    }

    public int height() {
        return color.getHeight(0);
    }
}
