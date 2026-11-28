package vorga.phazeclient.mixins;

import net.minecraft.client.entity.ClientAvatarState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ClientAvatarState.class)
public interface ClientAvatarStateAccessor {

    @Accessor("deltaMovementOnPreviousTick")
    Vec3 phaze$getLastVelocity();

    @Accessor("deltaMovementOnPreviousTick")
    void phaze$setLastVelocity(Vec3 velocity);
}
