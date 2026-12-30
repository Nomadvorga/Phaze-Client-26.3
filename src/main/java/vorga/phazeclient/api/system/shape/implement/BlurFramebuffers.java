package vorga.phazeclient.api.system.shape.implement;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import vorga.phazeclient.api.system.hud.HudBlurResolveKey;
import vorga.phazeclient.api.system.hud.MenuBlurCache;
import vorga.phazeclient.api.system.shape.implement.Blur.BlurRegion;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** One render-thread allocation domain. A failed resize must never publish a partially resized set. */
final class BlurFramebuffers {
    BlurFramebuffer input;
    BlurFramebuffer immediateInput;
    BlurFramebuffer menuInput;
    BlurFramebuffer hudHalfInput;
    BlurFramebuffer nametagInput;
    BlurFramebuffer halfA;
    BlurFramebuffer halfB;
    BlurFramebuffer quarterA;
    BlurFramebuffer quarterB;
    BlurFramebuffer menuOverlayInput;
    private final MenuBlurSlot[] menuBlurSlots = new MenuBlurSlot[MenuBlurCache.CAPACITY];
    private final BlurFramebuffer[] hudBlurSlots = new BlurFramebuffer[HudBlurCache.SLOT_COUNT];

    boolean needsResize(int width, int height) {
        return input == null || input.textureWidth != width || input.textureHeight != height;
    }

    void resize(int width, int height) {
        int halfWidth = Math.max(1, width / 2), halfHeight = Math.max(1, height / 2);
        int quarterWidth = Math.max(1, width / 4), quarterHeight = Math.max(1, height / 4);
        try {
            input = ensure(input, "phaze/blur/input", width, height);
            immediateInput = ensure(immediateInput, "phaze/blur/immediate_input", width, height);
            menuInput = ensure(menuInput, "phaze/blur/menu_input", width, height);
            hudHalfInput = ensure(hudHalfInput, "phaze/blur/hud_half_input", halfWidth, halfHeight);
            // Resize the label target lazily at its actual divisor, never via an intermediate size.
            halfA = ensure(halfA, "phaze/blur/half_a", halfWidth, halfHeight);
            halfB = ensure(halfB, "phaze/blur/half_b", halfWidth, halfHeight);
            quarterA = ensure(quarterA, "phaze/blur/quarter_a", quarterWidth, quarterHeight);
            quarterB = ensure(quarterB, "phaze/blur/quarter_b", quarterWidth, quarterHeight);
            for (MenuBlurSlot slot : menuBlurSlots) {
                if (slot == null) continue;
                slot.discardResolve();
                slot.framebuffer.resize(width, height);
            }
            for (BlurFramebuffer slot : hudBlurSlots) {
                if (slot != null) slot.resize(halfWidth, halfHeight);
            }
            // The overlay remains lazy until a modal actually requests a capture.
            if (menuOverlayInput != null) menuOverlayInput.resize(width, height);
        } catch (RuntimeException | Error failure) {
            delete(detach(), failure);
            throw failure;
        }
    }

    private static BlurFramebuffer ensure(BlurFramebuffer target, String label, int width, int height) {
        if (target == null) return new BlurFramebuffer(label, width, height, false);
        if (target.textureWidth != width || target.textureHeight != height) target.resize(width, height);
        return target;
    }

    BlurFramebuffer labelSource(int divisor) {
        int width = Math.max(1, input.textureWidth / divisor);
        int height = Math.max(1, input.textureHeight / divisor);
        try {
            return nametagInput = ensure(nametagInput, "phaze/blur/nametag_input", width, height);
        } catch (RuntimeException | Error failure) {
            // A failed resize can leave the new dimensions on a target with no attachments.
            BlurFramebuffer damaged = nametagInput;
            nametagInput = null;
            if (damaged != null) delete(List.of(damaged), failure);
            throw failure;
        }
    }

    BlurFramebuffer overlay() {
        if (menuOverlayInput == null) {
            menuOverlayInput = new BlurFramebuffer("phaze/blur/menu_overlay_input", input.textureWidth, input.textureHeight, false);
        }
        return menuOverlayInput;
    }

    void invalidateMenuResolves() {
        for (MenuBlurSlot slot : menuBlurSlots) if (slot != null) slot.resolvedKey = null;
    }

    MenuBlurSlot acquireMenuBlurSlot(MenuBlurCache.Entry<BlurRegion> entry) {
        int index = entry.index();
        MenuBlurSlot slot = menuBlurSlots[index];
        if (slot == null) {
            slot = new MenuBlurSlot(entry, new BlurFramebuffer("phaze/blur/slot_" + index,
                    input.textureWidth, input.textureHeight, false));
            menuBlurSlots[index] = slot;
        }
        return slot;
    }

    BlurFramebuffer acquireHudBlurSlot(int index) {
        BlurFramebuffer target = hudBlurSlots[index];
        if (target == null) {
            target = new BlurFramebuffer("phaze/blur/hud_slot_" + index,
                    hudHalfInput.textureWidth, hudHalfInput.textureHeight, false);
            hudBlurSlots[index] = target;
        }
        return target;
    }

    List<BlurFramebuffer> detach() {
        List<BlurFramebuffer> targets = new ArrayList<>();
        Collections.addAll(targets, input, immediateInput, menuInput, hudHalfInput, nametagInput,
                halfA, halfB, quarterA, quarterB, menuOverlayInput);
        input = menuInput = hudHalfInput = nametagInput = null;
        immediateInput = null;
        halfA = halfB = quarterA = quarterB = menuOverlayInput = null;
        for (MenuBlurSlot slot : menuBlurSlots) if (slot != null) {
            targets.add(slot.framebuffer);
            if (slot.resolved != null) targets.add(slot.resolved);
        }
        Arrays.fill(menuBlurSlots, null);
        Collections.addAll(targets, hudBlurSlots);
        Arrays.fill(hudBlurSlots, null);
        return targets;
    }

    static Throwable delete(List<BlurFramebuffer> targets, Throwable failure) {
        for (BlurFramebuffer target : targets) {
            if (target == null) continue;
            try { target.delete(); }
            catch (RuntimeException | Error problem) {
                if (failure == null) failure = problem;
                else if (failure != problem) failure.addSuppressed(problem);
            }
        }
        return failure;
    }

    static final class MenuBlurSlot {
        final MenuBlurCache.Entry<BlurRegion> entry;
        final BlurFramebuffer framebuffer;
        BlurFramebuffer resolved;
        HudBlurResolveKey resolvedKey;

        private MenuBlurSlot(MenuBlurCache.Entry<BlurRegion> entry, BlurFramebuffer framebuffer) {
            this.entry = entry;
            this.framebuffer = framebuffer;
        }

        void ensureResolve() {
            GpuTextureView view = resolved == null ? null : resolved.getColorAttachmentView();
            if (view == null || view.isClosed() || resolved.textureWidth != framebuffer.textureWidth
                    || resolved.textureHeight != framebuffer.textureHeight) {
                discardResolve();
                resolved = new BlurFramebuffer("phaze/blur/menu_resolved", framebuffer.textureWidth, framebuffer.textureHeight, false);
            }
        }

        private void discardResolve() {
            resolvedKey = null;
            BlurFramebuffer old = resolved;
            resolved = null;
            if (old != null) old.delete();
        }
    }
}
