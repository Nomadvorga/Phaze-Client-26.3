package vorga.phazeclient.mixins;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.CubeMap;
import net.minecraft.client.renderer.StagedVertexBuffer;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import vorga.phazeclient.api.system.gfx.PhazeCaptureMarker;
import vorga.phazeclient.api.system.gfx.PhazeGui;
import vorga.phazeclient.api.system.gfx.PhazeOffscreen;
import vorga.phazeclient.api.system.gfx.PhazeSegmentState;
import vorga.phazeclient.api.system.gfx.PhazeTarget;
import vorga.phazeclient.implement.menu.MenuPanoramaRenderer;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Supplier;

/**
 * Replays each {@link PhazeSegmentState} at its position in the vanilla GUI draw list, and draws what lies
 * between two {@link PhazeCaptureMarker}s into the capture's texture instead of the screen.
 */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererPhazeMixin {
    @Shadow
    private StagedVertexBuffer.Draw previousDraw;

    @Shadow
    @Final
    private List<?> draws;

    /** Segments and capture markers by their index in the draw list. */
    @Unique
    private final Int2ObjectMap<GuiElementRenderState> phaze$marks = new Int2ObjectOpenHashMap<>();

    /** Segments that only draw, by their draw: these are drawn inside vanilla's pass. */
    @Unique
    private final IdentityHashMap<Object, PhazeSegmentState> phaze$inline = new IdentityHashMap<>();

    /** Height of the capture being drawn minus the window's, in pixels: vanilla measures its scissor from the window's bottom. */
    @Unique
    private int phaze$scissorShift;

    @Inject(method = "addElementToMesh", at = @At("HEAD"))
    private void phaze$ownDraw(GuiElementRenderState elementState, CallbackInfo ci) {
        // A mark never shares a draw, so its index in the draw list is its own.
        if (elementState instanceof PhazeSegmentState || elementState instanceof PhazeCaptureMarker) this.previousDraw = null;
    }

    @Inject(method = "addElementToMesh", at = @At("TAIL"))
    private void phaze$indexMark(GuiElementRenderState elementState, CallbackInfo ci) {
        if (elementState instanceof PhazeSegmentState || elementState instanceof PhazeCaptureMarker) {
            int index = this.draws.size() - 1;
            this.phaze$marks.put(index, elementState);
            if (elementState instanceof PhazeSegmentState segment && segment.drawsOnly()) {
                this.phaze$inline.put(this.draws.get(index), segment);
            }
        }
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/CubeMap;render(FF)V"))
    private void phaze$menuPanorama(CubeMap vanilla, float rotX, float rotY, Operation<Void> original) {
        CubeMap selected = MenuPanoramaRenderer.takeFrameCubeMap();
        original.call(selected != null ? selected : vanilla, rotX, rotY);
    }

    /**
     * Vanilla draws one pass per range. A segment that needs passes of its own and a capture marker end that
     * pass and start the next; a segment that only draws stays inside it.
     */
    @WrapOperation(method = "draw", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/render/GuiRenderer;executeDrawRange(Ljava/util/function/Supplier;Lcom/mojang/blaze3d/pipeline/RenderTarget;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;II)V"))
    private void phaze$replaySegments(GuiRenderer self, Supplier<String> label, RenderTarget main, GpuBufferSlice dynamicTransforms,
                                      int startIndex, int endIndex, Operation<Void> original) {
        if (this.phaze$marks.isEmpty()) {
            original.call(self, label, main, dynamicTransforms, startIndex, endIndex);
            return;
        }
        // An end marker without its start in this range only ends a pass.
        int index = startIndex;
        while (index < endIndex) {
            index = this.phaze$drawRange(self, label, main, dynamicTransforms, null, index, endIndex, original);
        }
    }

    /** Draws {@code from..end} into {@code target} up to the end marker of the capture it belongs to; returns the index after it. */
    @Unique
    private int phaze$drawRange(GuiRenderer self, Supplier<String> label, RenderTarget target, GpuBufferSlice dynamicTransforms,
                                @Nullable GpuBufferSlice projection, int from, int end, Operation<Void> original) {
        int vanillaFrom = from;
        int index = from;
        while (index < end) {
            GuiElementRenderState mark = this.phaze$marks.get(index);
            if (mark == null || mark instanceof PhazeSegmentState inline && inline.drawsOnly()) {
                index++;
                continue;
            }
            if (index > vanillaFrom) {
                this.phaze$drawShared(self, label, target, dynamicTransforms, projection, vanillaFrom, index, original);
            }
            if (mark instanceof PhazeSegmentState segment) {
                PhazeGui.replay(segment, target, dynamicTransforms, projection);
                index++;
            } else {
                PhazeCaptureMarker marker = (PhazeCaptureMarker) mark;
                if (!marker.begin()) return index + 1;
                index = this.phaze$drawCapture(self, label, marker.capture(), dynamicTransforms, projection, index + 1, end, original);
            }
            vanillaFrom = index;
        }
        if (end > vanillaFrom) {
            this.phaze$drawShared(self, label, target, dynamicTransforms, projection, vanillaFrom, end, original);
        }
        return end;
    }

    /** One vanilla pass over {@code from..to}; the draw-only segments in it are readied first and drawn in that pass. */
    @Unique
    private void phaze$drawShared(GuiRenderer self, Supplier<String> label, RenderTarget target, GpuBufferSlice dynamicTransforms,
                                  @Nullable GpuBufferSlice projection, int from, int to, Operation<Void> original) {
        PhazeTarget shared = null;
        for (int index = from; index < to; index++) {
            if (!(this.phaze$marks.get(index) instanceof PhazeSegmentState segment)) continue;
            if (shared == null) {
                shared = new PhazeTarget(target.getColorTextureView(), target.getDepthTextureView(), dynamicTransforms, projection);
            }
            segment.prepare(shared);
        }
        original.call(self, label, target, dynamicTransforms, from, to);
    }

    @Inject(method = "executeDraw", at = @At("HEAD"))
    private void phaze$drawInlineSegment(GuiRenderer.Draw draw, RenderPass renderPass, CallbackInfo ci) {
        if (this.phaze$inline.isEmpty()) return;
        PhazeSegmentState segment = this.phaze$inline.get(draw);
        if (segment != null) segment.draw(renderPass);
    }

    /** Draws the content of a capture, which starts at {@code from}, into its texture; returns the index after its end marker. */
    @Unique
    private int phaze$drawCapture(GuiRenderer self, Supplier<String> label, PhazeOffscreen.Embedded capture,
                                  GpuBufferSlice outerTransforms, @Nullable GpuBufferSlice outerProjection,
                                  int from, int end, Operation<Void> original) {
        if (!capture.committed()) return this.phaze$skipCapture(from, end);
        PhazeTarget target = capture.open(outerTransforms, outerProjection);
        RenderTarget renderTarget = capture.renderTarget();
        GpuBufferSlice savedProjection = RenderSystem.getProjectionMatrixBuffer();
        ProjectionType savedType = RenderSystem.getProjectionType();
        int savedShift = this.phaze$scissorShift;
        try {
            // Vanilla draws take the projection from RenderSystem.
            if (target.projection() != null) RenderSystem.setProjectionMatrix(target.projection(), ProjectionType.ORTHOGRAPHIC);
            this.phaze$scissorShift = renderTarget.height
                    - Minecraft.getInstance().gameRenderer.gameRenderState().windowRenderState.height;
            return this.phaze$drawRange(self, label, renderTarget, target.dynamicTransforms(), target.projection(), from, end, original);
        } finally {
            this.phaze$scissorShift = savedShift;
            if (savedProjection != null) RenderSystem.setProjectionMatrix(savedProjection, savedType);
        }
    }

    @Unique
    private int phaze$skipCapture(int from, int end) {
        int depth = 1;
        for (int index = from; index < end; index++) {
            if (!(this.phaze$marks.get(index) instanceof PhazeCaptureMarker marker)) continue;
            depth += marker.begin() ? 1 : -1;
            if (depth == 0) return index + 1;
        }
        return end;
    }

    @WrapOperation(method = "enableScissor", at = @At(value = "INVOKE",
            target = "Lcom/mojang/renderpearl/api/commands/RenderPass;enableScissor(IIII)V"))
    private void phaze$captureScissor(RenderPass pass, int x, int y, int width, int height, Operation<Void> original) {
        int shifted = y + this.phaze$scissorShift;
        if (shifted < 0) {
            height = Math.max(0, height + shifted);
            shifted = 0;
        }
        original.call(pass, x, shifted, width, height);
    }

    @Inject(method = "render", at = @At("TAIL"))
    private void phaze$endFrame(CallbackInfo ci) {
        this.phaze$marks.clear();
        this.phaze$inline.clear();
        this.phaze$scissorShift = 0;
    }
}
