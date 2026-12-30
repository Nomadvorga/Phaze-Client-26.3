package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteOrder;

@Mixin(targets = "vorga.phazeclient.implement.cosmetics.BlockbenchWingModel", remap = false)
public abstract class CosmeticsBufferBuilderMixin {
    @Inject(method = "emitBatch([FLcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;IIZ)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private static void phaze$writeCosmetics(float[] data, VertexConsumer out, PoseStack.Pose pose,
                                             int light, int color, boolean reflected, CallbackInfo ci) {
        if (out.getClass() != BufferBuilder.class || ByteOrder.nativeOrder() != ByteOrder.LITTLE_ENDIAN
                || data.length == 0 || data.length % 23 != 0) return;
        var builder = (CosmeticsBufferBuilderAccessor) out;
        int count = data.length / 23 * 4;
        if (!builder.phaze$entityFormat() || builder.phaze$vertexSize() != 36
                || builder.phaze$topology() != PrimitiveTopology.QUADS
                || count > 0xFFFFFF - builder.phaze$vertices()) return;
        builder.phaze$ensureBuilding();
        builder.phaze$endLastVertex();
        long ptr = builder.phaze$buffer().reserve(count * 36);
        int rgba = ARGB.toABGR(color);
        var position = pose.pose();
        float m00 = position.m00(), m01 = position.m01(), m02 = position.m02();
        float m10 = position.m10(), m11 = position.m11(), m12 = position.m12();
        float m20 = position.m20(), m21 = position.m21(), m22 = position.m22();
        float m30 = position.m30(), m31 = position.m31(), m32 = position.m32();
        var norm = pose.normal();
        float n00 = norm.m00, n01 = norm.m01, n02 = norm.m02;
        float n10 = norm.m10, n11 = norm.m11, n12 = norm.m12;
        float n20 = norm.m20, n21 = norm.m21, n22 = norm.m22;
        for (int i = 0; i < data.length; i += 23) {
            float dx = data[i + 20], dy = data[i + 21], dz = data[i + 22];
            float nx = n00 * dx + n10 * dy + n20 * dz;
            float ny = n01 * dx + n11 * dy + n21 * dz;
            float nz = n02 * dx + n12 * dy + n22 * dz;
            float lengthSq = nx * nx + ny * ny + nz * nz;
            if (Math.abs(lengthSq - 1.0F) > 1.0E-3F && lengthSq > 1.0E-10F) {
                float inverse = (float) (1.0 / Math.sqrt(lengthSq));
                nx *= inverse; ny *= inverse; nz *= inverse;
            }
            int normal = phaze$pack(nx) | phaze$pack(ny) << 8 | phaze$pack(nz) << 16;
            for (int v = 0; v < 20; v += 5) {
                int j = i + (reflected ? 15 - v : v);
                float x = data[j], y = data[j + 1], z = data[j + 2];
                MemoryUtil.memPutFloat(ptr, m00 * x + m10 * y + m20 * z + m30);
                MemoryUtil.memPutFloat(ptr + 4, m01 * x + m11 * y + m21 * z + m31);
                MemoryUtil.memPutFloat(ptr + 8, m02 * x + m12 * y + m22 * z + m32);
                MemoryUtil.memPutInt(ptr + 12, rgba);
                MemoryUtil.memPutFloat(ptr + 16, data[j + 3]);
                MemoryUtil.memPutFloat(ptr + 20, data[j + 4]);
                MemoryUtil.memPutInt(ptr + 24, OverlayTexture.NO_OVERLAY);
                MemoryUtil.memPutInt(ptr + 28, light);
                MemoryUtil.memPutInt(ptr + 32, normal);
                ptr += 36;
            }
        }
        builder.phaze$setVertices(builder.phaze$vertices() + count);
        builder.phaze$setVertexPointer(ptr - 36);
        builder.phaze$setElementsToFill(0);
        ci.cancel();
    }

    @Unique private static int phaze$pack(float value) {
        return (int) (Math.clamp(value, -1F, 1F) * 127F) & 255;
    }
}
