package vorga.phazeclient.implement.features.modules.appearance;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.object.skull.SkullModel;
import net.minecraft.client.model.object.skull.SkullModelBase;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;

import java.util.WeakHashMap;

public final class ThreeDSkinsHelper {
    private record Layers(ThreeDSkinsMesh hat, ThreeDSkinsMesh jacket, ThreeDSkinsMesh leftArm,
                          ThreeDSkinsMesh rightArm, ThreeDSkinsMesh leftLeg, ThreeDSkinsMesh rightLeg) {}

    private static final WeakHashMap<AvatarRenderState, Layers> PENDING = new WeakHashMap<>();

    private ThreeDSkinsHelper() {}

    private static ThreeDSkinsMesh visible(ThreeDSkinsMesh mesh) {
        return mesh.isEmpty() ? null : mesh;
    }

    public static void preRender(PlayerModel model, AvatarRenderState state) {
        if (model == null || state == null) return;
        PENDING.remove(state);
        ThreeDSkins module = ThreeDSkins.getInstance();
        if (!module.isEnabled() || state.skin == null || (state.isInvisible && state.isInvisibleToPlayer
                && !state.appearsGlowing())) return;
        var player = Minecraft.getInstance().player;
        if (!module.showOthers.isValue() && (player == null || state.id != player.getId())) return;
        double distance = module.maxDistance.getValue();
        if (state.distanceToCameraSq > distance * distance) return;
        var baked = ThreeDSkinsVoxelizer.get(state.skin.body().texturePath());
        if (baked == null || !baked.hasAny()) return;
        boolean slim = state.skin.model() == PlayerModelType.SLIM;
        boolean arms = !state.isSpectator && module.sleeves3D.isValue();
        boolean legs = !state.isSpectator && module.pants3D.isValue();
        Layers layers = new Layers(
                state.showHat && module.hat3D.isValue() ? visible(baked.hat) : null,
                !state.isSpectator && state.showJacket && module.jacket3D.isValue() ? visible(baked.jacket) : null,
                arms && state.showLeftSleeve ? visible(slim ? baked.leftSleeveSlim : baked.leftSleeveWide) : null,
                arms && state.showRightSleeve ? visible(slim ? baked.rightSleeveSlim : baked.rightSleeveWide) : null,
                legs && state.showLeftPants ? visible(baked.leftPants) : null,
                legs && state.showRightPants ? visible(baked.rightPants) : null);
        if (layers.hat == null && layers.jacket == null && layers.leftArm == null && layers.rightArm == null
                && layers.leftLeg == null && layers.rightLeg == null) return;
        PENDING.put(state, layers);
        if (layers.hat != null) state.showHat = false;
        if (layers.jacket != null) state.showJacket = false;
        if (layers.leftArm != null) state.showLeftSleeve = false;
        if (layers.rightArm != null) state.showRightSleeve = false;
        if (layers.leftLeg != null) state.showLeftPants = false;
        if (layers.rightLeg != null) state.showRightPants = false;
    }

    public static void postRender(PlayerModel model, AvatarRenderState state, PoseStack matrices,
                                  SubmitNodeCollector collector, int light, int overlay) {
        Layers layers = PENDING.remove(state);
        if (layers == null) return;
        Identifier skin = state.skin.body().texturePath();
        boolean slim = state.skin.model() == PlayerModelType.SLIM;
        boolean ghost = state.isInvisible && !state.isInvisibleToPlayer;
        RenderType type = ghost ? RenderTypes.entityTranslucentCull(skin)
                : state.isInvisible ? RenderTypes.outline(skin) : RenderTypes.entityTranslucent(skin);
        int color = ghost ? 0x26FFFFFF : state.isInvisible ? 0xFF000000 | state.outlineColor : -1;
        model.setupAnim(state);
        submit(matrices, collector, type, model.head, layers.hat, SkinLayerPose.HEAD, slim, false, light, overlay, color, state.appearsGlowing()?0xFF000000|state.outlineColor:0);
        submit(matrices, collector, type, model.body, layers.jacket, SkinLayerPose.BODY, slim, false, light, overlay, color, state.appearsGlowing()?0xFF000000|state.outlineColor:0);
        submit(matrices, collector, type, model.rightArm, layers.rightArm, SkinLayerPose.ARM_RIGHT, slim, false, light, overlay, color, state.appearsGlowing()?0xFF000000|state.outlineColor:0);
        submit(matrices, collector, type, model.leftArm, layers.leftArm, SkinLayerPose.ARM_LEFT, slim, false, light, overlay, color, state.appearsGlowing()?0xFF000000|state.outlineColor:0);
        submit(matrices, collector, type, model.rightLeg, layers.rightLeg, SkinLayerPose.LEG, slim, false, light, overlay, color, state.appearsGlowing()?0xFF000000|state.outlineColor:0);
        submit(matrices, collector, type, model.leftLeg, layers.leftLeg, SkinLayerPose.LEG, slim, false, light, overlay, color, state.appearsGlowing()?0xFF000000|state.outlineColor:0);
    }

    public static ThreeDSkinsMesh firstPersonMesh(Identifier skin, PlayerModel model, ModelPart arm, boolean slim) {
        ThreeDSkins module = ThreeDSkins.getInstance();
        if (!module.isEnabled() || !module.sleeves3D.isValue()) return null;
        var baked = ThreeDSkinsVoxelizer.get(skin);
        if (baked == null || !baked.hasAny()) return null;
        return visible(arm == model.rightArm ? (slim ? baked.rightSleeveSlim : baked.rightSleeveWide)
                : (slim ? baked.leftSleeveSlim : baked.leftSleeveWide));
    }

    public static void renderFirstPerson(PoseStack matrices, SubmitNodeCollector collector, int light,
                                         Identifier skin, PlayerModel model, ModelPart arm, boolean slim, ThreeDSkinsMesh mesh) {
        submit(matrices, collector, RenderTypes.entityTranslucent(skin), arm, mesh,
                arm == model.rightArm ? SkinLayerPose.ARM_RIGHT : SkinLayerPose.ARM_LEFT,
                slim, true, light, OverlayTexture.NO_OVERLAY, -1, 0);
    }

    private static final class HeadBase {
        static final SkullModel MODEL = new SkullModel(SkullModel.createHumanoidHeadLayer().bakeRoot());
        static final ModelPart HEAD = MODEL.root().getChild("head");
        static { HEAD.getChild("hat").visible = false; }
    }

    public static boolean submitHead(PoseStack matrices, SubmitNodeCollector collector, int light, Identifier skin,
                                      RenderType type, int outlineColor, float animationPos) {
        ThreeDSkins module = ThreeDSkins.getInstance();
        if (!module.isEnabled() || !module.hat3D.isValue()) return false;
        var baked = ThreeDSkinsVoxelizer.get(skin);
        if (baked == null || baked.hat.isEmpty()) return false;
        var state = new SkullModelBase.State();
        state.animationPos = animationPos;
        HeadBase.MODEL.setupAnim(state);
        collector.submitModel(HeadBase.MODEL, state, matrices, type, light, OverlayTexture.NO_OVERLAY, outlineColor);
        submit(matrices, collector, type, HeadBase.HEAD, baked.hat, SkinLayerPose.SKULL, false, false,
                light, OverlayTexture.NO_OVERLAY, -1, outlineColor);
        return true;
    }

    private static void submit(PoseStack matrices, SubmitNodeCollector collector, RenderType type, ModelPart part,
                               ThreeDSkinsMesh mesh, int kind, boolean slim, boolean firstPerson,
                               int light, int overlay, int color, int outlineColor) {
        if (mesh == null || mesh.isEmpty() || !part.visible) return;
        matrices.pushPose();
        try {
            part.translateAndRotate(matrices);
            SkinLayerPose.apply(matrices, kind, slim, firstPerson);
            collector.submitCustomGeometry(matrices, type,
                    (entry, consumer) -> mesh.render(entry, consumer, light, overlay, color));
            if(outlineColor!=0&&!type.isOutline())type.outline().ifPresent(outline -> collector.submitCustomGeometry(matrices,outline,
                    (entry,consumer)->mesh.render(entry,consumer,light,overlay,outlineColor)));
        } finally {
            matrices.popPose();
        }
    }
}
