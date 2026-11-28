package vorga.phazeclient.api.system.colorcorrection;

import com.mojang.blaze3d.vertex.PoseStack;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

/** Passes submits on with the world colour correction of one target; lives for a single frame. */
public final class TintingSubmitCollector implements SubmitNodeCollector {
    private final SubmitNodeCollector root;
    private final OrderedSubmitNodeCollector delegate;
    private final WorldColorTint tint;
    private final TintingVertexConsumer geometryConsumer;
    private Int2ObjectOpenHashMap<TintingSubmitCollector> orders;

    private TintingSubmitCollector(SubmitNodeCollector root, OrderedSubmitNodeCollector delegate, WorldColorTint tint) {
        this.root = root;
        this.delegate = delegate;
        this.tint = tint;
        this.geometryConsumer = new TintingVertexConsumer(tint);
    }

    /** Returns {@code original} itself when the target has no colour correction. */
    public static SubmitNodeCollector wrap(SubmitNodeCollector original, WorldColorCorrectionController.Target target) {
        if (original == null
                || original instanceof TintingSubmitCollector
                || !WorldColorCorrectionController.needsColorTransform(target)) {
            return original;
        }
        return new TintingSubmitCollector(original, original, new WorldColorTint(target));
    }

    @Override
    public OrderedSubmitNodeCollector order(int order) {
        if (orders == null) {
            orders = new Int2ObjectOpenHashMap<>();
        }
        TintingSubmitCollector ordered = orders.get(order);
        if (ordered == null) {
            ordered = new TintingSubmitCollector(root, root.order(order), tint);
            orders.put(order, ordered);
        }
        return ordered;
    }

    @Override
    public <S> void submitModel(
            Model<? super S> model,
            S state,
            PoseStack poseStack,
            RenderType renderType,
            int lightCoords,
            int overlayCoords,
            int tintedColor,
            @Nullable UvMapping uvMapping,
            int outlineColor
    ) {
        delegate.submitModel(
                model,
                state,
                poseStack,
                renderType,
                lightCoords,
                tint.overlay(overlayCoords, tintedColor),
                tint.color(tintedColor),
                uvMapping,
                outlineColor
        );
    }

    @Override
    public <S> void submitCrumblingOverlay(
            Model<? super S> model,
            S state,
            PoseStack poseStack,
            RenderType renderType,
            int lightCoords,
            int overlayCoords,
            int tintedColor,
            ModelFeatureRenderer.CrumblingOverlay crumblingOverlay
    ) {
        delegate.submitCrumblingOverlay(
                model,
                state,
                poseStack,
                renderType,
                lightCoords,
                tint.overlay(overlayCoords, tintedColor),
                tint.color(tintedColor),
                crumblingOverlay
        );
    }

    @Override
    public void submitBlockModel(
            PoseStack poseStack,
            RenderType renderType,
            List<BlockStateModelPart> parts,
            int[] tintLayers,
            int lightCoords,
            int overlayCoords,
            int outlineColor
    ) {
        delegate.submitBlockModel(poseStack, renderType, parts, tintLayers, lightCoords, tint.quadOverlay(overlayCoords), outlineColor);
    }

    @Override
    public void submitItem(
            PoseStack poseStack,
            ItemDisplayContext displayContext,
            int lightCoords,
            int overlayCoords,
            int outlineColor,
            int[] tintLayers,
            ItemQuads quads,
            ItemStackRenderState.FoilType foilType
    ) {
        delegate.submitItem(
                poseStack, displayContext, lightCoords, tint.quadOverlay(overlayCoords), outlineColor, tintLayers, quads, foilType
        );
    }

    @Override
    public void submitCustomGeometry(PoseStack poseStack, RenderType renderType, SubmitNodeCollector.CustomGeometryRenderer renderer) {
        TintingVertexConsumer consumer = geometryConsumer;
        delegate.submitCustomGeometry(poseStack, renderType, (pose, buffer) -> renderer.render(pose, consumer.wrap(buffer)));
    }

    @Override
    public void submitText(
            PoseStack poseStack,
            float x,
            float y,
            FormattedCharSequence string,
            boolean dropShadow,
            Font.DisplayMode displayMode,
            int lightCoords,
            int color,
            int backgroundColor,
            int outlineColor
    ) {
        delegate.submitText(
                poseStack,
                x,
                y,
                string,
                dropShadow,
                displayMode,
                lightCoords,
                tint.color(color),
                backgroundColor == 0 ? 0 : tint.color(backgroundColor),
                outlineColor == 0 ? 0 : tint.color(outlineColor)
        );
    }

    @Override
    public void submitTextBackground(
            PoseStack poseStack, float x0, float y0, float x1, float y1, int color, Font.DisplayMode displayMode, int lightCoords
    ) {
        delegate.submitTextBackground(poseStack, x0, y0, x1, y1, tint.color(color), displayMode, lightCoords);
    }

    @Override
    public void submitShapeOutline(PoseStack poseStack, VoxelShape shape, RenderType renderType, int color, float width, boolean afterTerrain) {
        delegate.submitShapeOutline(poseStack, shape, renderType, tint.color(color), width, afterTerrain);
    }

    @Override
    public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
        delegate.submitShadow(poseStack, radius, pieces);
    }

    @Override
    public void submitNameTag(
            PoseStack poseStack,
            @Nullable Vec3 nameTagAttachment,
            int offset,
            Component name,
            boolean seeThrough,
            int lightCoords,
            CameraRenderState camera
    ) {
        delegate.submitNameTag(poseStack, nameTagAttachment, offset, name, seeThrough, lightCoords, camera);
    }

    @Override
    public void submitFlame(PoseStack poseStack, EntityRenderState renderState, Quaternionf rotation) {
        delegate.submitFlame(poseStack, renderState, rotation);
    }

    @Override
    public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leashState) {
        delegate.submitLeash(poseStack, leashState);
    }

    @Override
    public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState movingBlockRenderState, int outlineColor) {
        delegate.submitMovingBlock(poseStack, movingBlockRenderState, outlineColor);
    }

    @Override
    public void submitBreakingBlockModel(PoseStack poseStack, List<BlockStateModelPart> parts, int progress, boolean isBlockTranslucent) {
        delegate.submitBreakingBlockModel(poseStack, parts, progress, isBlockTranslucent);
    }

    @Override
    public void submitQuadParticleGroup(QuadParticleRenderState particles) {
        delegate.submitQuadParticleGroup(particles);
    }

    @Override
    public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group group, CameraRenderState camera, boolean onTop) {
        delegate.submitGizmoPrimitives(group, camera, onTop);
    }
}
