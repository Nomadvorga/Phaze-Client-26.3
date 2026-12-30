package vorga.phazeclient.implement.features.modules.appearance;

import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import com.mojang.blaze3d.vertex.PoseStack;

import java.util.ArrayList;
import java.util.List;

final class SkinLayersRuntimeCapture extends SubmitNodeStorage {
    record Draw(String pipeline, List<float[]> vertices) {}
    final List<Draw> draws = new ArrayList<>();

    private List<Draw> finish() {
        drainPhases(phase -> phase.sortInto((node, translucent) -> {
            if (node instanceof net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<?> model) captureModel(model);
            else if (node instanceof net.minecraft.client.renderer.feature.CustomFeatureRenderer.Submit custom) {
                Recorder out=recorder(custom.renderType());
                custom.customGeometryRenderer().render(custom.pose(),out);out.finish();
            } else throw new AssertionError("Unexpected native skin scenario feature: "+node.getClass().getName());
        }));
        return draws;
    }

    private <S> void captureModel(net.minecraft.client.renderer.feature.ModelFeatureRenderer.Submit<S> node) {
        Recorder recorder=recorder(node.renderType());
        VertexConsumer out=recorder;
        if(node.sheetedDecalPose()!=null) out=new com.mojang.blaze3d.vertex.SheetedDecalTextureGenerator(out,node.sheetedDecalPose(),1);
        else if(node.uvMapping()!=null)out=node.uvMapping().wrap(out);
        PoseStack poses=new PoseStack();poses.last().pose().set(node.pose().pose());poses.last().normal().set(node.pose().normal());
        node.model().setupAnim(node.state());
        node.model().renderToBuffer(poses,out,node.lightCoords(),node.overlayCoords(),node.tintedColor());
        recorder.finish();
    }

    private static com.mojang.math.Transformation headTransform(int yaw,net.minecraft.core.Direction facing) {
        return facing!=null ? net.minecraft.client.renderer.blockentity.SkullBlockRenderer.TRANSFORMATIONS.wallTransformation(facing)
                : new com.mojang.math.Transformation(new org.joml.Matrix4f().translation(.5f,0,.5f).rotateY((float)Math.toRadians(-yaw)).scale(-1,-1,1));
    }

    private static void heads(net.minecraft.client.Minecraft client,
                              net.minecraft.client.player.RemotePlayer player,
                              net.minecraft.resources.Identifier skin, java.util.Map<String, List<Draw>> results) {
        var stack = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.PLAYER_HEAD);
        var profile = net.minecraft.world.item.component.ResolvableProfile.createResolved(player.getGameProfile());
        stack.set(net.minecraft.core.component.DataComponents.PROFILE, profile);
        for (var display : net.minecraft.world.item.ItemDisplayContext.values()) for (int outline : new int[]{0, 0xFF26A3E8}) {
            SkinLayersRuntimeCapture queue = new SkinLayersRuntimeCapture();
            // Native item extraction owns the context transform; invoking the special renderer alone would miss it.
            var itemState=new net.minecraft.client.renderer.item.ItemStackRenderState();
            client.getItemModelResolver().updateForNonLiving(itemState,stack,display,player);
            itemState.submit(new PoseStack(),queue,15728880,655360,outline);
            results.put("head-item-" + display + "-" + (outline != 0), queue.finish());
        }
        for (int distance : new int[]{0, 13, 14, 15, 28}) for (int yaw : new int[]{0, 45, 170})
        for (var facing : new net.minecraft.core.Direction[]{null, net.minecraft.core.Direction.NORTH,
                net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST}) {
            var blockState = facing == null ? net.minecraft.world.level.block.Blocks.PLAYER_HEAD.defaultBlockState()
                    : net.minecraft.world.level.block.Blocks.PLAYER_WALL_HEAD.defaultBlockState().setValue(net.minecraft.world.level.block.WallSkullBlock.FACING, facing);
            var block = new net.minecraft.world.level.block.entity.SkullBlockEntity(client.player.blockPosition().offset(distance, 0, 0), blockState);
            block.setLevel(client.level);
            block.applyComponentsFromItemStack(stack);
            net.minecraft.client.renderer.blockentity.BlockEntityRenderer<net.minecraft.world.level.block.entity.SkullBlockEntity,
                    net.minecraft.client.renderer.blockentity.state.SkullBlockRenderState> renderer = client.getBlockEntityRenderDispatcher().getRenderer(block);
            var state = renderer.createRenderState();
            renderer.extractRenderState(block, state, 1, client.player.position(), null);
            state.transformation = headTransform(yaw,facing);
            state.lightCoords = 15728880;
            SkinLayersRuntimeCapture queue = new SkinLayersRuntimeCapture();
            client.getBlockEntityRenderDispatcher().submit(state, new PoseStack(), queue,
                    new net.minecraft.client.renderer.state.level.CameraRenderState());
            results.put("head-block-" + distance + "-" + yaw + "-" + facing, queue.finish());
            if (distance == 0 && yaw == 0 && facing == null) skullData("block", block);
        }
    }

    private static void skullData(String name, Object object) {
        if (!net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("skinlayers3d")) return;
        try {
            Class<?> data = Class.forName("dev.tr7zw.skinlayers.api.SkullData");
            System.out.println("Reference public SkullData " + name + "=" + data.isInstance(object)
                    + (data.isInstance(object) ? "; mesh=" + (data.getMethod("getMesh").invoke(object) != null) : ""));
        } catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    static java.util.Map<String, List<Draw>> scenarios(net.minecraft.client.Minecraft client,
            net.minecraft.client.player.RemotePlayer player, net.minecraft.resources.Identifier skin) {
        var renderer = (net.minecraft.client.renderer.entity.player.AvatarRenderer<net.minecraft.client.player.RemotePlayer>)(Object)client.getEntityRenderDispatcher().getRenderer(player);
        vorga.phazeclient.testsupport.SkinLayersFixtureSkin.current = player.getSkin();
        vorga.phazeclient.testsupport.SkinLayersFixtureSkin.profileId = player.getGameProfile().id();
        player.setPos(client.player.getX(), client.player.getY(), client.player.getZ());
        java.util.Map<String, List<Draw>> results = new java.util.LinkedHashMap<>();
        heads(client, player, skin, results);
        for (boolean left : new boolean[]{false, true}) for (boolean sleeve : new boolean[]{false, true}) {
            SkinLayersRuntimeCapture queue = new SkinLayersRuntimeCapture();
            if (left) renderer.renderLeftHand(new PoseStack(), queue, 15728880, skin, sleeve);
            else renderer.renderRightHand(new PoseStack(), queue, 15728880, skin, sleeve);
            results.put("arm-" + left + "-" + sleeve, queue.finish());
        }
        for (int angle : new int[]{0, 45, 170}) for (net.minecraft.core.Direction facing : new net.minecraft.core.Direction[]{
                null, net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH,
                net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST}) {
            SkinLayersRuntimeCapture queue = new SkinLayersRuntimeCapture();
            var model = net.minecraft.client.renderer.blockentity.SkullBlockRenderer.createModel(
                    client.getEntityModels(), net.minecraft.world.level.block.SkullBlock.Types.PLAYER);
            PoseStack poses=new PoseStack();poses.mulPose(headTransform(angle,facing).getMatrix());
            net.minecraft.client.renderer.blockentity.SkullBlockRenderer.submitSkull(0,poses,queue,15728880,model,
                    net.minecraft.client.renderer.blockentity.SkullBlockRenderer.getPlayerSkinRenderTypeCutout(skin),0,null);
            results.put("head-" + angle + "-" + facing, queue.finish());
        }
        for (int variant = 0; variant < 12; variant++) {
            player.setPos(client.player.getX(), client.player.getY(), client.player.getZ());
            var state = renderer.createRenderState();
            renderer.extractRenderState(player, state, 1);
            stable(state);
            state.distanceToCameraSq = 0;
            state.showHat = state.showJacket = state.showLeftSleeve = state.showRightSleeve = true;
            state.showLeftPants = state.showRightPants = true;
            if (variant < 6) {
                switch (variant) {
                    case 0 -> state.showHat = false;
                    case 1 -> state.showJacket = false;
                    case 2 -> state.showLeftSleeve = false;
                    case 3 -> state.showRightSleeve = false;
                    case 4 -> state.showLeftPants = false;
                    case 5 -> state.showRightPants = false;
                }
            } else if (variant == 6) state.isSpectator = true;
            else if (variant == 7) state.isInvisible = true;
            else if (variant == 8) { state.isInvisible = true; state.isInvisibleToPlayer = true; }
            else if (variant == 9) state.outlineColor = 0xFF26A3E8;
            else if (variant == 10) { state.isInvisible = true; state.outlineColor = 0xFF26A3E8; }
            else { state.isInvisible = true; state.isInvisibleToPlayer = true; state.outlineColor = 0xFF26A3E8; }
            SkinLayersRuntimeCapture queue = new SkinLayersRuntimeCapture();
            renderer.submit(state, new PoseStack(), queue, new net.minecraft.client.renderer.state.level.CameraRenderState());
            results.put("visibility-" + variant, queue.finish());
        }
        for (double distance : new double[]{0, 13.9, 14, 14.1, 28}) for (int pose = 0; pose < (distance == 0 ? 10 : 1); pose++) {
            player.setPos(client.player.getX() + distance, client.player.getY(), client.player.getZ());
            var state = renderer.createRenderState();
            renderer.extractRenderState(player, state, 1);
            stable(state);
            state.distanceToCameraSq = distance * distance;
            state.showHat = state.showJacket = state.showLeftSleeve = state.showRightSleeve = true;
            state.showLeftPants = state.showRightPants = true;
            state.isCrouching = pose == 1;
            state.isVisuallySwimming = pose == 2; state.swimAmount = pose == 2 ? 1 : 0;
            state.isFallFlying = pose == 3;
            state.isPassenger = pose == 4;
            if (pose == 5) state.bedOrientation = net.minecraft.core.Direction.EAST;
            if (pose == 6) { state.yRot = 37; state.xRot = -23; state.bodyRot = 18; }
            if (pose == 7) { state.swingAnimation = .6f; state.currentSwing = new net.minecraft.world.entity.LivingEntity.SwingDescription(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, 6); state.walkAnimationSpeed = .8f; state.walkAnimationPos = 2.3f; }
            if (pose == 8) state.hasRedOverlay = true;
            if (pose == 9) { state.lightCoords = 0x00400030; state.ageInTicks = 17; }
            state.pose = pose == 1 ? net.minecraft.world.entity.Pose.CROUCHING
                    : pose == 2 ? net.minecraft.world.entity.Pose.SWIMMING : net.minecraft.world.entity.Pose.STANDING;
            SkinLayersRuntimeCapture queue = new SkinLayersRuntimeCapture();
            renderer.submit(state, new PoseStack(), queue, new net.minecraft.client.renderer.state.level.CameraRenderState());
            results.put("player-" + distance + "-" + pose, queue.finish());
        }
        vorga.phazeclient.testsupport.SkinLayersFixtureSkin.current = null;
        return results;
    }

    private static void stable(net.minecraft.client.renderer.entity.state.AvatarRenderState state) {
        state.ageInTicks = 0;
        state.bodyRot = 0; state.yRot = 0; state.xRot = 0;
        state.walkAnimationSpeed = 0; state.walkAnimationPos = 0;
        state.nameTag = null;
    }

    private Recorder recorder(RenderType layer) {
        Recorder recorder = new Recorder();
        draws.add(new Draw(layer.pipeline().getLocation().toString(), recorder.vertices));
        return recorder;
    }

    private static final class Recorder implements VertexConsumer {
        final List<float[]> vertices=new ArrayList<>();
        float x,y,z,u,v,nx,ny,nz;boolean pending;
        int r=255,g=255,b=255,a=255,overlayU,overlayV,lightU,lightV;
        void finish(){if(pending){vertices.add(new float[]{x,y,z,u,v,nx,ny,nz,r,g,b,a,overlayU,overlayV,lightU,lightV});pending=false;}}
        public VertexConsumer addVertex(float x,float y,float z){finish();this.x=x;this.y=y;this.z=z;pending=true;return this;}
        public VertexConsumer setUv(float u,float v){this.u=u;this.v=v;return this;}
        public VertexConsumer setNormal(float x,float y,float z){nx=x;ny=y;nz=z;return this;}
        public VertexConsumer setColor(int r,int g,int b,int a){this.r=r;this.g=g;this.b=b;this.a=a;return this;}
        public VertexConsumer setColor(int argb){return setColor(argb>>16&255,argb>>8&255,argb&255,argb>>>24);}
        public VertexConsumer setUv1(int u,int v){overlayU=u;overlayV=v;return this;}
        public VertexConsumer setUv2(int u,int v){lightU=u;lightV=v;return this;}
        public VertexConsumer setLineWidth(float width){return this;}
        public VertexConsumer setUv3(float u,float v){return this;}
    }
}
