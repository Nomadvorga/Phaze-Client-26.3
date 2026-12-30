package vorga.phazeclient.implement.features.modules.appearance;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.pipeline.TextureTarget;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.platform.Lighting;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import com.mojang.blaze3d.vertex.VertexConsumer;
import vorga.phazeclient.implement.cosmetics.CosmeticTestRender;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.fog.FogRenderer;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import org.joml.Quaternionf;
import vorga.phazeclient.api.system.hud.HudPassState;
import vorga.phazeclient.api.system.render.QueuedVertexConsumers;
import vorga.phazeclient.testsupport.ClientGpu;

import java.util.LinkedHashMap;
import java.util.Map;

final class ThreeDSkinsGpuParity {
    private static final Identifier SKIN = Identifier.fromNamespaceAndPath("phaze", "tests/skins-gpu-parity");
    private static final int BACKGROUND = 0xFF193146;

    static void run() {
        Minecraft client = Minecraft.getInstance();
        ThreeDSkins module = ThreeDSkins.getInstance();
        boolean enabled = module.isState(), others = module.showOthers.isValue();
        boolean hat = module.hat3D.isValue(), jacket = module.jacket3D.isValue();
        boolean sleeves = module.sleeves3D.isValue(), pants = module.pants3D.isValue();
        vorga.phazeclient.api.system.gfx.PhazeOffscreen target = ClientGpu.framebuffer("3D skins parity", 384, 384, true);
        long channels = 0;
        int scenarios = 0, maximumDifference = 0;
        try (FogRenderer fog = new FogRenderer(); var ignored = vorga.phazeclient.api.system.hud.Render2DState.capture()) {
            module.setStateSilent(true);
            module.showOthers.setValue(true);
            module.hat3D.setValue(true);
            module.jacket3D.setValue(true);
            module.sleeves3D.setValue(true);
            module.pants3D.setValue(true);
            RenderSystem.disableScissorForRenderTypeDraws();
            RenderSystem.getModelViewStack().identity();
            client.gameRenderer.lighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
            RenderSystem.setShaderFog(fog.getBuffer(FogRenderer.FogMode.NONE));
            ClientGpu.useOrtho(ClientGpu.orthoYDown(384, 384), true);
            
            
            for (int pattern = 1; pattern <= 3; pattern++) {
                NativeImage image = new NativeImage(64, 64, true);
                for (int y = 0; y < 64; y++) for (int x = 0; x < 64; x++) {
                    int alpha = ThreeDSkinsGeometryChecks.occupied(pattern, x, y) ? ((x + y) % 3 == 0 ? 127 : 255) : 0;
                    image.setPixel(x, y, alpha << 24 | ((x * 31 + y * 7) & 255) << 16
                            | ((y * 29 + 73) & 255) << 8 | ((x * 19 + 37) & 255));
                }
                ThreeDSkinsVoxelizer.capture(SKIN, image);
                client.getTextureManager().register(SKIN,
                        new DynamicTexture(() -> "3D Skins GPU fixture", image));
                for (boolean slim : new boolean[]{false, true}) {
                    PlayerModel model = new PlayerModel(LayerDefinition.create(
                            PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
                    for (int pose = 0; pose < 4; pose++) for (int mode = 0; mode < 3; mode++) {
                        byte[] before = render(target, model, slim, pose, mode, false);
                        byte[] after = render(target, model, slim, pose, mode, true);
                        int painted = 0;
                        for (int pixel = 0; pixel < before.length; pixel += 4) {
                            if ((before[pixel] & 255) != 0x19 || (before[pixel + 1] & 255) != 0x31
                                    || (before[pixel + 2] & 255) != 0x46) painted++;
                        }
                        require(painted > 100, "GPU positive control missing: " + pattern + "/" + slim + "/" + pose + "/" + mode
                                + "; reference=" + pixelBounds(before) + "; optimized=" + pixelBounds(after));
                        for (int i = 0; i < before.length; i++) {
                            int difference = Math.abs((before[i] & 255) - (after[i] & 255));
                            maximumDifference = Math.max(maximumDifference, difference);
                            require(difference <= 1, "3D skins GPU pixel mismatch at channel " + i);
                        }
                        channels += before.length;
                        scenarios++;
                    }
                }
            }
        } finally {
            client.getTextureManager().release(SKIN);
            target.close();
            module.hat3D.setValue(hat);
            module.jacket3D.setValue(jacket);
            module.sleeves3D.setValue(sleeves);
            module.pants3D.setValue(pants);
            module.showOthers.setValue(others);
            module.setStateSilent(enabled);
        }
        System.out.println("3D Skins GPU parity passed: " + scenarios + " scenarios; " + channels
                + " channels; max channel difference " + maximumDifference + "; every image has a positive control");
    }

    private static byte[] render(vorga.phazeclient.api.system.gfx.PhazeOffscreen target, PlayerModel model, boolean slim,
                                 int pose, int mode, boolean optimized) {
        ClientGpu.clear(target,BACKGROUND);CosmeticTestRender.clearDepth(target);
        AvatarRenderState state = state(slim, pose, mode);
        PoseStack matrices = new PoseStack();
        matrices.translate(192, 126, 0);
        matrices.scale(105, 105, 105);
        matrices.rotate(new Quaternionf().rotationXYZ(.18f, .55f + pose * .6f, -.07f));
        ThreeDSkinsReference.Queue queue = new ThreeDSkinsReference.Queue();
        ThreeDSkinsHelper.preRender(model,state);
        model.setupAnim(state);
        if (optimized) {
            ThreeDSkinsHelper.postRender(model, state, matrices, queue.api, 15728880, OverlayTexture.NO_OVERLAY);
        } else {
            QueuedVertexConsumers old = QueuedVertexConsumers.borrow();
            RenderType layer = mode == 1 ? RenderTypes.entityTranslucentCull(SKIN)
                    : mode == 2 ? RenderTypes.outline(SKIN) : RenderTypes.entityTranslucent(SKIN);
            int color = mode == 1 ? 0x26FFFFFF : mode == 2 ? 0xFF26A3E8 : 0xFFFFFFFF;
            VertexConsumer consumer = old.getBuffer(layer);
            var baked = ThreeDSkinsVoxelizer.get(SKIN);
            part(matrices, model.head, baked.hat, consumer, color, SkinLayerPose.HEAD, slim);
            part(matrices, model.body, baked.jacket, consumer, color, SkinLayerPose.BODY, slim);
            part(matrices, model.rightArm, slim ? baked.rightSleeveSlim : baked.rightSleeveWide, consumer, color, SkinLayerPose.ARM_RIGHT, slim);
            part(matrices, model.leftArm, slim ? baked.leftSleeveSlim : baked.leftSleeveWide, consumer, color, SkinLayerPose.ARM_LEFT, slim);
            part(matrices, model.rightLeg, baked.rightPants, consumer, color, SkinLayerPose.LEG, slim);
            part(matrices, model.leftLeg, baked.leftPants, consumer, color, SkinLayerPose.LEG, slim);
            old.flush(queue.api);
        }
        try (CosmeticTestRender buffers = new CosmeticTestRender()) {
            queue.replay(buffers);
            buffers.draw(target);
        }
        return ClientGpu.readRgba(target);
    }

    private static void part(PoseStack matrices, ModelPart part, ThreeDSkinsMesh mesh, VertexConsumer consumer, int color, int kind, boolean slim) {
        if (!part.visible) return;
        matrices.pushPose();
        part.translateAndRotate(matrices);
        SkinLayerPose.apply(matrices, kind, slim, false);
        ThreeDSkinsReference.render(mesh, matrices.last(), consumer, 15728880, OverlayTexture.NO_OVERLAY, color);
        matrices.popPose();
    }

    private static AvatarRenderState state(boolean slim, int pose, int mode) {
        AvatarRenderState state = new AvatarRenderState();
        ClientAsset.Texture asset = new ClientAsset.Texture() {
            @Override public Identifier id() { return SKIN; }
            @Override public Identifier texturePath() { return SKIN; }
        };
        state.skin = new PlayerSkin(asset, null, null, slim ? PlayerModelType.SLIM : PlayerModelType.WIDE, false);
        state.pose = pose == 1 ? Pose.CROUCHING : pose == 2 ? Pose.SWIMMING : Pose.STANDING;
        state.scale = state.ageScale = 1;
        state.isCrouching = pose == 1;
        state.isVisuallySwimming = pose == 2;
        state.isFallFlying = pose == 3;
        state.swimAmount = pose == 2 ? 1 : 0;
        state.isInvisible = mode != 0;
        state.isInvisibleToPlayer = mode == 2;
        state.outlineColor = mode == 2 ? 0xFF26A3E8 : 0;
        state.showHat = state.showJacket = state.showLeftSleeve = state.showRightSleeve = true;
        state.showLeftPants = state.showRightPants = true;
        return state;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    /** Raw readback diagnostics, independent of screenshot flipping or image encoders. */
    private static String pixelBounds(byte[] rgba) {
        int count = 0, minX = 384, minY = 384, maxX = -1, maxY = -1;
        for (int pixel = 0; pixel < rgba.length; pixel += 4) {
            if ((rgba[pixel] & 255) == 0x19 && (rgba[pixel + 1] & 255) == 0x31
                    && (rgba[pixel + 2] & 255) == 0x46) continue;
            int index = pixel / 4, x = index % 384, y = index / 384;
            count++;
            minX = Math.min(minX, x); minY = Math.min(minY, y);
            maxX = Math.max(maxX, x); maxY = Math.max(maxY, y);
        }
        return count + "px/[" + minX + "," + minY + ".." + maxX + "," + maxY + "]";
    }
}
