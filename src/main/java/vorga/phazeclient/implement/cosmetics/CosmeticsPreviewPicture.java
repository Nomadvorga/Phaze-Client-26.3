package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Pose;
import org.joml.Matrix3x2fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.jspecify.annotations.Nullable;
import vorga.phazeclient.mixins.PictureInPictureRendererAccessor;

/**
 * The player wearing the previewed cosmetic, as a GUI picture. The player's render state is only extracted
 * for the frames that redraw the picture.
 *
 * @param feetX the feet from the picture's horizontal centre, in blocks
 * @param feetY the feet from the picture's bottom edge, in blocks
 * @param scale GUI pixels per block
 * @param alpha fades the finished picture, not the entity
 */
public record CosmeticsPreviewPicture(
        LocalPlayer player,
        String selection,
        float yaw,
        float alpha,
        float feetX,
        float feetY,
        Quaternionfc rotation,
        int x0,
        int y0,
        int x1,
        int y1,
        float scale,
        Matrix3x2fc pose,
        @Nullable ScreenRectangle scissorArea,
        @Nullable ScreenRectangle bounds
) implements PictureInPictureRenderState {

    public static final class Renderer extends PictureInPictureRenderer<CosmeticsPreviewPicture> {
        // The player plus an imported cosmetic is the most expensive thing in the menu: an unchanged
        // picture is redrawn at this rate at most and shown again in between.
        private static final long REFRESH_NS = 1_000_000_000L / 60L;

        private final EntityRenderDispatcher dispatcher;
        private String drawnSelection;
        private float drawnYaw;
        private long drawnAtNs;

        public Renderer(Minecraft client) {
            this.dispatcher = client.getEntityRenderDispatcher();
        }

        @Override
        public Class<CosmeticsPreviewPicture> getRenderStateClass() {
            return CosmeticsPreviewPicture.class;
        }

        @Override
        protected boolean textureIsReadyToBlit(CosmeticsPreviewPicture picture) {
            return picture.selection().equalsIgnoreCase(drawnSelection)
                    && Float.floatToIntBits(picture.yaw()) == Float.floatToIntBits(drawnYaw)
                    && System.nanoTime() - drawnAtNs < REFRESH_NS;
        }

        @Override
        protected void renderToTexture(CosmeticsPreviewPicture picture, PoseStack poseStack, SubmitNodeCollector collector) {
            drawnSelection = picture.selection();
            drawnYaw = picture.yaw();
            drawnAtNs = System.nanoTime();
            Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
            poseStack.translate(picture.feetX(), picture.feetY(), 0.0F);
            poseStack.rotate(picture.rotation());
            CameraRenderState camera = new CameraRenderState();
            camera.orientation = new Quaternionf().rotateY((float) Math.PI);
            EntityRenderState state = extract(picture);
            CosmeticsRenderer.renderPreview(picture.selection(), picture.alpha(), picture.yaw(), () ->
                    dispatcher.submit(state, camera, 0.0, 0.0, 0.0, poseStack, collector));
        }

        private EntityRenderState extract(CosmeticsPreviewPicture picture) {
            LocalPlayer player = picture.player();
            EntityRenderState[] extracted = new EntityRenderState[1];
            Pose previousPose = player.getPose();
            try {
                player.setPose(Pose.STANDING);
                CosmeticsRenderer.renderPreview(picture.selection(), picture.alpha(), picture.yaw(), () ->
                        extracted[0] = dispatcher.extractEntity(player, 1.0F));
            } finally {
                player.setPose(previousPose);
            }
            EntityRenderState state = extracted[0];
            state.lightCoords = LightCoordsUtil.FULL_BRIGHT;
            state.shadowPieces.clear();
            state.outlineColor = 0;
            return state;
        }

        @Override
        protected void blitTexture(CosmeticsPreviewPicture picture, GuiRenderState guiRenderState) {
            // The picture is premultiplied, so fading it scales all four channels.
            int fade = Mth.clamp(Math.round(picture.alpha() * 255.0F), 0, 255);
            guiRenderState.addBlitToCurrentLayer(new BlitRenderState(
                    RenderPipelines.GUI_TEXTURED_PREMULTIPLIED_ALPHA,
                    TextureSetup.singleTexture(
                            ((PictureInPictureRendererAccessor) (Object) this).phaze$textureView(),
                            RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST)
                    ),
                    picture.pose(),
                    picture.x0(),
                    picture.y0(),
                    picture.x1(),
                    picture.y1(),
                    0.0F,
                    1.0F,
                    1.0F,
                    0.0F,
                    (fade << 24) | (fade << 16) | (fade << 8) | fade,
                    picture.scissorArea(),
                    null
            ));
        }

        @Override
        protected String getTextureLabel() {
            return "cosmetics preview";
        }
    }
}
