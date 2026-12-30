package vorga.phazeclient.implement.hud;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import org.joml.Quaternionfc;
import org.jspecify.annotations.Nullable;

public record PaperDollPicture(
        EntityRenderState[] entities,
        double[] offsets,
        float feetX,
        float feetY,
        Quaternionfc rotation,
        Quaternionfc camera,
        int x0,
        int y0,
        int x1,
        int y1,
        float scale,
        org.joml.Matrix3x2f pose,
        @Nullable ScreenRectangle scissorArea,
        @Nullable ScreenRectangle bounds
) implements PictureInPictureRenderState {
    public PaperDollPicture {
        if (offsets.length != entities.length * 3) throw new IllegalArgumentException("One xyz offset per entity required");
        entities = entities.clone();
        offsets = offsets.clone();
        rotation = new org.joml.Quaternionf(rotation);
        camera = new org.joml.Quaternionf(camera);
        pose = new org.joml.Matrix3x2f(pose);
    }


    public static final class Renderer extends PictureInPictureRenderer<PaperDollPicture> {
        private final EntityRenderDispatcher dispatcher;

        public Renderer(Minecraft client) {
            this.dispatcher = client.getEntityRenderDispatcher();
        }

        @Override
        public Class<PaperDollPicture> getRenderStateClass() {
            return PaperDollPicture.class;
        }

        @Override
        protected void renderToTexture(PaperDollPicture picture, PoseStack poseStack, SubmitNodeCollector collector) {
            Minecraft.getInstance().gameRenderer.lighting().setupFor(Lighting.Entry.ENTITY_IN_UI);
            poseStack.translate(picture.feetX(), picture.feetY(), 0.0F);
            poseStack.rotate(picture.rotation());
            CameraRenderState camera = new CameraRenderState();
            camera.orientation.set(picture.camera());
            PaperDollRenderer.submit(dispatcher, picture, camera, poseStack, collector);
        }

        @Override
        protected String getTextureLabel() {
            return "paper doll";
        }
    }
}
