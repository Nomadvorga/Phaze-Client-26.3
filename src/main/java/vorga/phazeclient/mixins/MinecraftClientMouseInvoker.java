package vorga.phazeclient.mixins;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public interface MinecraftClientMouseInvoker {
    @Invoker("startAttack")
    boolean phaze$invokeDoAttack();

    @Invoker("startUseItem")
    void phaze$invokeDoItemUse();

    @Invoker("continueAttack")
    void phaze$invokeHandleBlockBreaking(boolean breaking);
}
