package vorga.phazeclient.mixins;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractScrollArea;
import net.minecraft.client.gui.components.AbstractSelectionList;
import net.minecraft.client.input.MouseButtonEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import vorga.phazeclient.implement.features.modules.other.Animations;

@Mixin(AbstractScrollArea.class)
public abstract class ScrollableWidgetSmoothScrollMixin {
    @Shadow private double scrollAmount;
    @Shadow public abstract void setScrollAmount(double amount);
    @Shadow public abstract int maxScrollAmount();

    @Unique private double phaze$targetScroll;
    @Unique private double phaze$displayScroll;
    @Unique private long phaze$lastFrameNanos;
    @Unique private boolean phaze$initialized;
    @Unique private boolean phaze$dragging;
    @Unique private boolean phaze$applyingFrame;

    @Unique
    private boolean phaze$smooth() {
        if (!((Object) this instanceof AbstractSelectionList<?>)) return false;
        Animations module = Animations.getInstance();
        return module != null && module.isListSmoothScrollEnabled();
    }

    @Unique
    private void phaze$syncScroll(boolean initialized) {
        phaze$targetScroll = phaze$displayScroll = scrollAmount;
        phaze$initialized = initialized;
        phaze$lastFrameNanos = 0L;
    }

    @Inject(method = "setScrollAmount", at = @At("TAIL"), require = 1)
    private void phaze$captureTarget(double amount, CallbackInfo ci) {
        if (phaze$applyingFrame) return;
        boolean smooth = phaze$smooth();
        if (!smooth || phaze$dragging || !phaze$initialized) {
            phaze$syncScroll(smooth);
            return;
        }
        phaze$targetScroll = scrollAmount;
        scrollAmount = phaze$displayScroll = Math.min(phaze$displayScroll, maxScrollAmount());
    }

    @Inject(method = "mouseDragged", at = @At("HEAD"), require = 1)
    private void phaze$dragHead(MouseButtonEvent event, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        phaze$dragging = true;
    }

    @Inject(method = "mouseDragged", at = @At("RETURN"), require = 1)
    private void phaze$dragTail(MouseButtonEvent event, double dx, double dy, CallbackInfoReturnable<Boolean> cir) {
        phaze$dragging = false;
    }

    @ModifyArg(method = "mouseScrolled", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/components/AbstractScrollArea;setScrollAmount(D)V"), require = 1)
    private double phaze$wheelDelta(double next) {
        if (!((Object) this instanceof AbstractSelectionList<?>)) return next;
        Animations module = Animations.getInstance();
        if (module == null || !module.isEnabled()) return next;
        boolean smooth = module.isListSmoothScrollEnabled();
        if (smooth && !phaze$initialized) phaze$syncScroll(true);
        // Chain rapid ticks from the pending goal, keeping the displayed position intact.
        double anchor = smooth ? phaze$targetScroll : scrollAmount;
        return anchor + (next - scrollAmount) * module.linesPerScroll();
    }

    @Inject(method = "extractScrollbar", at = @At("HEAD"), require = 1)
    private void phaze$tickDecay(GuiGraphicsExtractor graphics, int x, int y, CallbackInfo ci) {
        boolean smooth = phaze$smooth();
        if (!smooth || !phaze$initialized) {
            phaze$syncScroll(smooth);
            return;
        }
        long now = System.nanoTime();
        double dt = phaze$lastFrameNanos == 0L ? 1.0 / 60 : Math.min(0.25, (now - phaze$lastFrameNanos) * 1e-9);
        phaze$lastFrameNanos = now;
        if (scrollAmount == phaze$targetScroll) return;
        Animations module = Animations.getInstance();
        double decay = Math.pow(module.smoothnessForSpeed(module.listSpeed.getValue()), dt);
        double next = phaze$targetScroll + (scrollAmount - phaze$targetScroll) * decay;
        if (Math.abs(next - phaze$targetScroll) < 0.5) next = phaze$targetScroll;

        // In 26.3 AbstractSelectionList.setScrollAmount also repositions the cached rows.
        phaze$applyingFrame = true;
        try {
            setScrollAmount(next);
            phaze$displayScroll = scrollAmount;
            if (next != scrollAmount) phaze$targetScroll = scrollAmount;
        } finally {
            phaze$applyingFrame = false;
        }
    }
}
