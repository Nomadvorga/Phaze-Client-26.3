package vorga.phazeclient.mixins;

import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.feature.FeatureFrameContext;
import net.minecraft.client.renderer.feature.RenderTypeFeatureRenderer;
import net.minecraft.client.renderer.oit.OitStage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.implement.cosmetics.CosmeticsGpuRenderer;
import java.util.ArrayList;
import java.util.List;

@Mixin(RenderTypeFeatureRenderer.class)
public abstract class CosmeticsFeatureMixin {
    @Unique private final List<List<CosmeticsGpuRenderer.Draw>> phaze$groups = new ArrayList<>();

    @ModifyVariable(method = "prepareGroup", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private List<CustomFeatureRenderer.Submit> phaze$prepare(List<CustomFeatureRenderer.Submit> nodes) {
        if (!((Object) this instanceof CustomFeatureRenderer)) return nodes;
        List<CosmeticsGpuRenderer.Draw> draws = new ArrayList<>();
        phaze$groups.add(draws);
        return CosmeticsGpuRenderer.prepare(nodes, draws);
    }

    @Inject(method = "executeGroup", at = @At("TAIL"))
    private void phaze$execute(FeatureFrameContext context, OitStage stage, RenderPass pass, int index,
                               List<?> nodes, boolean translucent, CallbackInfo ci) {
        if (index < phaze$groups.size()) {
            for (var draw : phaze$groups.get(index)) draw.execute(pass, stage);
        }
    }

    @Inject(method = "finishExecute", at = @At("TAIL"))
    private void phaze$finish(FeatureFrameContext context, CallbackInfo ci) { phaze$groups.clear(); }
}
