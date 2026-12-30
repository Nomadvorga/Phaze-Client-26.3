package vorga.phazeclient.mixins;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.graphics.NoRender;

@Mixin(ClientLevel.class)
public abstract class ClientLevelBreakParticlesMixin {

    @Inject(method = "addDestroyBlockEffect", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$cancelBreakParticles(BlockPos pos, BlockState state, CallbackInfo ci) {
        NoRender mod = NoRender.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        if (mod.particles.isValue() || mod.breakBlockParticles.isValue()) {
            ci.cancel();
        }
    }

    @Inject(method = "addBreakingBlockEffects", at = @At("HEAD"), cancellable = true, require = 1)
    private void phaze$cancelBreakingParticles(BlockPos pos, Direction direction, boolean allFaces, CallbackInfo ci) {
        NoRender mod = NoRender.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        if (mod.particles.isValue() || mod.breakBlockParticles.isValue()) {
            ci.cancel();
        }
    }
}
