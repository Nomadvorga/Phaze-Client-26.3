package vorga.phazeclient.mixins;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.other.NoRender;

/** NoRender's "break block particles" toggle: the level spawns both kinds of block shards. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelBreakParticlesMixin {

    /**
     * Cancel the burst of block-shard particles vanilla emits when a
     * block finishes breaking. This is the single funnel for every
     * break source - own digging, neighbour break, world events.
     */
    @Inject(method = "addDestroyBlockEffect", at = @At("HEAD"), cancellable = true, require = 0)
    private void phaze$cancelBreakParticles(BlockPos pos, BlockState state, CallbackInfo ci) {
        NoRender mod = NoRender.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        // The broader {@code Particles} toggle already cancels every
        // particle individually when it is created, so it doesn't need
        // to be re-checked here. Only the dedicated break-block toggle
        // gates this fast-path early-return.
        if (mod.breakBlockParticles.isValue()) {
            ci.cancel();
        }
    }

    /**
     * Cancel the smaller per-tick particles that vanilla emits while
     * a block is being mined (one shard per dig tick, before the
     * block has actually broken). Distinct from {@link
     * #phaze$cancelBreakParticles} but visually part of the same
     * "breaking a block" experience - one toggle controls both so
     * users don't have to track the engine's internal split.
     */
    @Inject(method = "addBreakingBlockEffects", at = @At("HEAD"), cancellable = true, require = 0)
    private void phaze$cancelBreakingParticles(BlockPos pos, Direction direction, boolean allFaces, CallbackInfo ci) {
        NoRender mod = NoRender.getInstance();
        if (mod == null || !mod.isEnabled()) {
            return;
        }
        if (mod.breakBlockParticles.isValue()) {
            ci.cancel();
        }
    }
}
