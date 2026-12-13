package vorga.phazeclient.mixins;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.ByteOrder;

/** Reserve all four vertices per baked quad in one operation on vanilla entity buffers. */
@Mixin(targets = "vorga.phazeclient.implement.cosmetics.BlockbenchWingModel", remap = false)
public abstract class CosmeticsBufferBuilderMixin {
    @Inject(method = "emitBatch([FLcom/mojang/blaze3d/vertex/VertexConsumer;Lcom/mojang/blaze3d/vertex/PoseStack$Pose;II)V",
            at = @At("HEAD"), cancellable = true, require = 1)
    private static void phaze$writeCosmetics(float[] data, VertexConsumer out, PoseStack.Pose pose,
                                             int light, int color, CallbackInfo ci) {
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
        Vector3f vector = new Vector3f();
        for (int i = 0; i < data.length; i += 23) {
            pose.normal().transform(data[i + 20], data[i + 21], data[i + 22], vector);
            float lengthSq = vector.lengthSquared();
            if (lengthSq > 1.0E-10F && Math.abs(lengthSq - 1) > 1.0E-3F) vector.normalize();
            int normal = phaze$pack(vector.x) | phaze$pack(vector.y) << 8 | phaze$pack(vector.z) << 16;
            for (int j = i; j < i + 20; j += 5) {
                pose.pose().transformPosition(data[j], data[j + 1], data[j + 2], vector);
                MemoryUtil.memPutFloat(ptr, vector.x);
                MemoryUtil.memPutFloat(ptr + 4, vector.y);
                MemoryUtil.memPutFloat(ptr + 8, vector.z);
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
