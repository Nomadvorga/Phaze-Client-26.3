package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.GlobalSettingsUniform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.api.system.colorcorrection.WorldColorShaderHelper;
import vorga.phazeclient.implement.features.modules.other.ChunkAnimator;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Appends the world colour correction of the shader-side targets and the World Animator parameters to vanilla's
 * {@code Globals} block, the one block every vanilla draw has bound. The mod's copy of {@code minecraft:globals.glsl} declares the extra
 * members; sliders reach the shaders the next frame without rebuilding anything.
 */
@Mixin(GlobalSettingsUniform.class)
public abstract class GlobalSettingsUniformWorldColorMixin {

    @Unique
    private static final int PHAZE$EXTRA_BYTES = WorldColorShaderHelper.BLOCK_BYTES + ChunkAnimator.GLOBALS_BYTES;

    @Unique
    private final ByteBuffer phaze$extended = ByteBuffer
            .allocateDirect(GlobalSettingsUniform.UBO_SIZE + PHAZE$EXTRA_BYTES)
            .order(ByteOrder.nativeOrder());

    @ModifyArg(
            method = "<init>",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createBuffer(Ljava/util/function/Supplier;IJ)Lcom/mojang/renderpearl/api/buffers/GpuBuffer;"
            ),
            index = 2,
            require = 1
    )
    private long phaze$growBuffer(long size) {
        return size + PHAZE$EXTRA_BYTES;
    }

    @ModifyArg(
            method = "update",
            at = @At(
                    value = "INVOKE",
                    target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;writeToBuffer(Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Ljava/nio/ByteBuffer;)V"
            ),
            index = 1,
            require = 1
    )
    private ByteBuffer phaze$appendWorldColor(ByteBuffer vanilla) {
        ByteBuffer out = phaze$extended;
        out.clear();
        out.put(vanilla.duplicate());
        // The vec4 members that follow start on a 16-byte boundary.
        out.position(GlobalSettingsUniform.UBO_SIZE);
        WorldColorShaderHelper.putBlock(out);
        ChunkAnimator.getInstance().putGlobals(out);
        return out.flip();
    }
}
