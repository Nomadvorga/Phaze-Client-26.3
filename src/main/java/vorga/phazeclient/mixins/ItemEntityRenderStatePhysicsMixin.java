package vorga.phazeclient.mixins;

import net.minecraft.client.renderer.entity.state.ItemEntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import vorga.phazeclient.api.system.itemphysics.ItemPhysicsStateAccess;

@Mixin(ItemEntityRenderState.class)
public class ItemEntityRenderStatePhysicsMixin implements ItemPhysicsStateAccess {

    @Unique
    private int phaze$physicsEntityId = -1;

    @Override
    public int phaze$getPhysicsEntityId() {
        return phaze$physicsEntityId;
    }

    @Override
    public void phaze$setPhysicsEntityId(int entityId) {
        phaze$physicsEntityId = entityId;
    }
}
