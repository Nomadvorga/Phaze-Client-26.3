package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.gfx.PhazeGui;

@Mixin(GuiRenderState.class)
public abstract class GuiRenderStatePhazeMixin {
    @Shadow
    private GuiRenderState.Node current;

    @Unique
    private GuiRenderState.Node phaze$root;
    @Unique
    private GuiRenderState.Node phaze$top;

    @Inject(method = {"addGuiElement", "addText", "addItem", "addPicturesInPictureState", "nextStratum", "blurBeforeThisStratum"},
            at = @At("HEAD"), require = 6)
    private void phaze$closeSegment(CallbackInfo ci) {
        PhazeGui.closeSegment((GuiRenderState) (Object) this);
    }

    @Inject(method = "nextStratum", at = @At("TAIL"), require = 1)
    private void phaze$trackStratum(CallbackInfo ci) {
        this.phaze$root = this.current;
        this.phaze$top = this.current;
    }

    @Inject(method = "up", at = @At("TAIL"), require = 1)
    private void phaze$trackTop(CallbackInfo ci) {
        if (this.current.parent == this.phaze$top) this.phaze$top = this.current;
    }

    @ModifyExpressionValue(method = "navigateToAboveHighestElementWithIntersectingBounds",
            at = @At(value = "INVOKE", target = "Ljava/util/List;getLast()Ljava/lang/Object;"), require = 1)
    private Object phaze$startAtTop(Object root) {
        GuiRenderState.Node top = this.phaze$top;
        return root == this.phaze$root && top != null ? top : root;
    }
}
