package vorga.phazeclient.mixins;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.gui.render.pip.GuiEntityRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import vorga.phazeclient.implement.cosmetics.CosmeticPlayerPreviewRenderer;
import vorga.phazeclient.implement.cosmetics.CosmeticGuiElementRenderer;
@Mixin(GameRenderer.class)
public abstract class CosmeticPreviewRegistrationMixin {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/render/GuiRenderer;<init>(Lnet/minecraft/client/renderer/state/gui/GuiRenderState;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;Ljava/util/List;)V"), index = 2, require = 1)
    private List<PictureInPictureRenderer<?>> phaze$previewRenderers(List<PictureInPictureRenderer<?>> vanilla) {
        List<PictureInPictureRenderer<?>> result = new ArrayList<>(vanilla.size() + 1);
        for (PictureInPictureRenderer<?> renderer : vanilla) {
            result.add(renderer instanceof GuiEntityRenderer ? new CosmeticPlayerPreviewRenderer() : renderer);
        }
        result.add(new CosmeticGuiElementRenderer());
        return result;
    }
}
