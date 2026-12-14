package vorga.phazeclient.mixins;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.Entity;
import vorga.phazeclient.implement.cosmetics.CosmeticsState;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.features.modules.hud.ComboCounterHud;

/**
 * Client hooks for player footsteps and the combo counter.
 *
 * <h3>Combo counter</h3>
 * On HEAD of {@code attack}, advance the combo counter only when
 * the target is another {@code PlayerEntity} that isn't ourselves.
 * Hits on mobs / armour stands / item frames don't increment the
 * counter so it tracks PvP combos exclusively.
 */
@Mixin(Player.class)
public abstract class PlayerEntityMixin {
    @Inject(method = "playStepSound(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V", at = @At("TAIL"), require = 1)
    private void phaze$ankleBells(BlockPos pos, BlockState block, CallbackInfo ci) {
        if (!((Object) this instanceof LocalPlayer player) || player.isInWater()
                || player.isSilent() || player.isInvisible() || player.isSpectator()) return;
        if ("jingle_bell_anklet_boots".equals(CosmeticsState.getInstance().equippedSelection(CosmeticsState.CosmeticType.BOOTS))) {
            player.playSound(SoundEvents.AMETHYST_BLOCK_CHIME, .16F, 1.55F);
        }
    }

    @Inject(method = "attack", at = @At("HEAD"))
    private void phaze$onAttack(Entity target, CallbackInfo ci) {
        if (!((Object) this instanceof LocalPlayer)) return;
        if (!(target instanceof Player player)) return;
        if (target == (Object) this) return;
        ComboCounterHud.getInstance().onAttack(player);
    }
}
