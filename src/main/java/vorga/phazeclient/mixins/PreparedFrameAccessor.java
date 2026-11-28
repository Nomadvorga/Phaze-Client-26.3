package vorga.phazeclient.mixins;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(FeatureRenderDispatcher.PreparedFrame.class)
public interface PreparedFrameAccessor {

    @Accessor("context")
    FeatureFrameContext phaze$getContext();

    @Invoker("executePhase")
    void phaze$executePhase(FeatureRenderPhase<?> phase, FeatureFrameContext context, RenderPass renderPass);
}
