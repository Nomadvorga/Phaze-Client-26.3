package vorga.phazeclient.api.system.render;

import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.pipeline.TextureTarget;

/** Real GPU ownership checks. All attachments stay in a private, disposable framebuffer. */
public final class PortDepthCycles {
    private PortDepthCycles() {}

    public static void verify(Minecraft client) {
        var source = new TextureTarget("phaze/depth ownership", 128, 96, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
        try (var depth = new LabelDepth()) {
            for (int i = 0; i < 64; i++) {
                var view = source.getDepthTextureView();
                depth.beginFrame();
                if (depth.forPass(view) != view) throw new AssertionError("Previous frame depth escaped");
                depth.capture(view.texture());
                var copy = depth.forPass(view);
                if (copy == view || copy.isClosed()) throw new AssertionError("Missing depth snapshot");
                depth.capture(view.texture());
                if (depth.forPass(view) != copy) throw new AssertionError("Repeated capture allocated another copy");
                depth.beginFrame();
                if (depth.forPass(view) != view) throw new AssertionError("Stale occlusion after frame reset");
                source.resize(128 + ((i + 1) & 1), 96);
                var resized = source.getDepthTextureView();
                depth.capture(resized.texture());
                var next = depth.forPass(resized);
                if (!copy.isClosed() || next == resized || next.isClosed()) throw new AssertionError("Bad resize ownership");
                var texture = next.texture();
                depth.close();
                depth.close();
                if (!next.isClosed() || !texture.isClosed() || depth.forPass(resized) != resized || resized.isClosed()) {
                    throw new AssertionError("Depth release leaked or closed the source attachment");
                }
            }
        } finally {
            source.destroyBuffers();
        }
    }
}
