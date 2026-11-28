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

/** Mod draws recorded so far are placed below whatever vanilla adds next. */
@Mixin(GuiRenderState.class)
public abstract class GuiRenderStatePhazeMixin {
    @Shadow
    private GuiRenderState.Node current;

    /** Root and topmost node of the newest stratum. */
    @Unique
    private GuiRenderState.Node phaze$root;
    @Unique
    private GuiRenderState.Node phaze$top;

    @Inject(method = {"addGuiElement", "addText", "addItem", "addPicturesInPictureState", "nextStratum", "blurBeforeThisStratum"},
            at = @At("HEAD"))
    private void phaze$closeSegment(CallbackInfo ci) {
        PhazeGui.closeSegment((GuiRenderState) (Object) this);
    }

    @Inject(method = "nextStratum", at = @At("TAIL"))
    private void phaze$trackStratum(CallbackInfo ci) {
        this.phaze$root = this.current;
        this.phaze$top = this.current;
    }

    @Inject(method = "up", at = @At("TAIL"))
    private void phaze$trackTop(CallbackInfo ci) {
        if (this.current.parent == this.phaze$top) this.phaze$top = this.current;
    }

    /**
     * Vanilla finds the topmost node by walking up from the stratum's root for every element. Each run of
     * mod draws adds a layer, so with the mod that walk grows with the number of elements already added;
     * starting it at the remembered top leaves it nothing to walk.
     */
    @ModifyExpressionValue(method = "navigateToAboveHighestElementWithIntersectingBounds",
            at = @At(value = "INVOKE", target = "Ljava/util/List;getLast()Ljava/lang/Object;"))
    private Object phaze$startAtTop(Object root) {
        GuiRenderState.Node top = this.phaze$top;
        return root == this.phaze$root && top != null ? top : root;
    }
}
