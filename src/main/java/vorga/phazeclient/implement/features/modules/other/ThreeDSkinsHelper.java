package vorga.phazeclient.implement.features.modules.other;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.resources.Identifier;
import com.mojang.blaze3d.vertex.PoseStack;

/**
 * 3D Skins renderer that operates in pure additive/subtractive mode:
 * 1. preRender: Switches the vanilla 2D second layers off in the render state, which is where the model takes
 *    their visibility from when it is drawn.
 * 2. postRender: Submits clean extruded 3D voxels attached directly to the model's limb transforms.
 *
 * This completely avoids mutating ModelPart.cuboids lists, guaranteeing 100% compatibility
 * with Sodium, Iris, ImmediatelyFast, and Entity Culling.
 */
public final class ThreeDSkinsHelper {

    private static boolean activeForCurrentEntity = false;
    private static ThreeDSkinsVoxelizer.BakedSkinLayers currentBaked = null;
    private static boolean currentIsSlim = false;

    private ThreeDSkinsHelper() {}

    public static void preRender(PlayerModel model, AvatarRenderState state) {
        activeForCurrentEntity = false;
        currentBaked = null;
        if (model == null || state == null) return;

        ThreeDSkins module = ThreeDSkins.getInstance();
        if (module == null || !module.isEnabled()) return;

        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        boolean isLocal = player != null && state.id == player.getId();
        if (!isLocal && !module.showOthers.isValue()) return;

        // Distance LOD check
        if (player != null && !isLocal) {
            double dx = player.getX() - state.x;
            double dy = player.getY() - state.y;
            double dz = player.getZ() - state.z;
            double maxDist = module.maxDistance.getValue();
            if (dx * dx + dy * dy + dz * dz > maxDist * maxDist) return;
        }

        Identifier skinId = state.skin != null ? state.skin.body().texturePath() : null;
        if (skinId == null) return;

        ThreeDSkinsVoxelizer.BakedSkinLayers baked = ThreeDSkinsVoxelizer.get(skinId);
        if (baked == null || !baked.hasAny()) return;

        activeForCurrentEntity = true;
        currentBaked = baked;
        currentIsSlim = state.skin != null && state.skin.model() == PlayerModelType.SLIM;

        // Hide vanilla flat 2D layers that are replaced by 3D voxels
        if (module.hat3D.isValue() && !baked.hat.isEmpty()) {
            state.showHat = false;
        }
        if (module.jacket3D.isValue() && !baked.jacket.isEmpty()) {
            state.showJacket = false;
        }
        if (module.sleeves3D.isValue()) {
            List<ThreeDSkinsVoxelizer.VoxelQuad> leftSleeve = currentIsSlim ? baked.leftSleeveSlim : baked.leftSleeveWide;
            List<ThreeDSkinsVoxelizer.VoxelQuad> rightSleeve = currentIsSlim ? baked.rightSleeveSlim : baked.rightSleeveWide;
            if (leftSleeve != null && !leftSleeve.isEmpty()) {
                state.showLeftSleeve = false;
            }
            if (rightSleeve != null && !rightSleeve.isEmpty()) {
                state.showRightSleeve = false;
            }
        }
        if (module.pants3D.isValue()) {
            if (!baked.leftPants.isEmpty()) {
                state.showLeftPants = false;
            }
            if (!baked.rightPants.isEmpty()) {
                state.showRightPants = false;
            }
        }
    }

    public static void postRender(
            PlayerModel model,
            AvatarRenderState state,
            PoseStack matrices,
            SubmitNodeCollector collector,
            int light,
            int overlay
    ) {
        if (!activeForCurrentEntity || currentBaked == null || model == null || state == null) {
            activeForCurrentEntity = false;
            currentBaked = null;
            return;
        }

        ThreeDSkins module = ThreeDSkins.getInstance();
        if (module == null || !module.isEnabled()) {
            activeForCurrentEntity = false;
            currentBaked = null;
            return;
        }

        Identifier skinId = state.skin != null ? state.skin.body().texturePath() : null;
        if (skinId == null) {
            activeForCurrentEntity = false;
            currentBaked = null;
            return;
        }

        // Skin pixels are binary alpha, not blended glass. Cutout keeps the
        // pass in the opaque/cutout pipeline and avoids the expensive sorted
        // translucent queue for every player in a crowd.
        RenderType renderType = RenderTypes.entityCutout(skinId);

        // 1. Hat (attached to head)
        if (module.hat3D.isValue() && !currentBaked.hat.isEmpty()) {
            matrices.pushPose();
            transformPart(matrices, model.head);
            matrices.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
            submitQuads(collector, renderType, matrices, currentBaked.hat, light, overlay);
            matrices.popPose();
        }

        // 2. Jacket (attached to body)
        if (module.jacket3D.isValue() && !currentBaked.jacket.isEmpty()) {
            matrices.pushPose();
            transformPart(matrices, model.body);
            matrices.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
            submitQuads(collector, renderType, matrices, currentBaked.jacket, light, overlay);
            matrices.popPose();
        }

        // 3. Sleeves (attached to rightArm and leftArm)
        if (module.sleeves3D.isValue()) {
            List<ThreeDSkinsVoxelizer.VoxelQuad> rightSleeve = currentIsSlim ? currentBaked.rightSleeveSlim : currentBaked.rightSleeveWide;
            if (rightSleeve != null && !rightSleeve.isEmpty()) {
                matrices.pushPose();
                model.rightArm.translateAndRotate(matrices);
                matrices.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
                submitQuads(collector, renderType, matrices, rightSleeve, light, overlay);
                matrices.popPose();
            }

            List<ThreeDSkinsVoxelizer.VoxelQuad> leftSleeve = currentIsSlim ? currentBaked.leftSleeveSlim : currentBaked.leftSleeveWide;
            if (leftSleeve != null && !leftSleeve.isEmpty()) {
                matrices.pushPose();
                model.leftArm.translateAndRotate(matrices);
                matrices.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
                submitQuads(collector, renderType, matrices, leftSleeve, light, overlay);
                matrices.popPose();
            }
        }

        // 4. Pants (attached to rightLeg and leftLeg)
        if (module.pants3D.isValue()) {
            if (!currentBaked.rightPants.isEmpty()) {
                matrices.pushPose();
                model.rightLeg.translateAndRotate(matrices);
                matrices.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
                submitQuads(collector, renderType, matrices, currentBaked.rightPants, light, overlay);
                matrices.popPose();
            }

            if (!currentBaked.leftPants.isEmpty()) {
                matrices.pushPose();
                model.leftLeg.translateAndRotate(matrices);
                matrices.scale(1.0f / 16.0f, 1.0f / 16.0f, 1.0f / 16.0f);
                submitQuads(collector, renderType, matrices, currentBaked.leftPants, light, overlay);
                matrices.popPose();
            }
        }

        activeForCurrentEntity = false;
        currentBaked = null;
    }

    /** ModelPart#rotate applies only orientation; vanilla render also applies
     * the part pivot. Missing that translation was the source of the visible
     * gap between the baked layer and the player model. */
    private static void transformPart(PoseStack matrices, ModelPart part) {
        // MatrixStack is already in world/block units here. The voxel
        // coordinates are converted to blocks by the scale that follows, so
        // the model pivot must be converted independently. Using raw model
        // units made arms and legs jump several blocks away.
        matrices.translate(part.x / 16.0f, part.y / 16.0f, part.z / 16.0f);
        part.translateAndRotate(matrices);
    }

    private static void submitQuads(
            SubmitNodeCollector collector,
            RenderType renderType,
            PoseStack matrices,
            List<ThreeDSkinsVoxelizer.VoxelQuad> quads,
            int light,
            int overlay
    ) {
        collector.submitCustomGeometry(matrices, renderType, (entry, consumer) -> {
            Matrix4f posMatrix = entry.pose();
            Vector3f position = new Vector3f();
            Vector3f normal = new Vector3f();
            for (int i = 0, size = quads.size(); i < size; i++) {
                ThreeDSkinsVoxelizer.VoxelQuad quad = quads.get(i);
                Vector3f faceNormal = quad.normal();
                // One normal per face, and whole vertices: the buffer writes those in one go.
                entry.transformNormal(faceNormal.x(), faceNormal.y(), faceNormal.z(), normal);
                for (ThreeDSkinsVoxelizer.VoxelVertex v : quad.vertices()) {
                    posMatrix.transformPosition(v.x(), v.y(), v.z(), position);
                    consumer.addVertex(position.x, position.y, position.z, 0xFFFFFFFF, v.u(), v.v(), overlay, light,
                            normal.x, normal.y, normal.z);
                }
            }
        });
    }
}
