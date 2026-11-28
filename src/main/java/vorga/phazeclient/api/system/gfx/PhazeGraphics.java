package vorga.phazeclient.api.system.gfx;

import com.mojang.blaze3d.platform.Window;
import java.util.Deque;
import java.util.List;
import java.util.function.BiFunction;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.BlitRenderState;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.metadata.gui.GuiMetadataSection;
import net.minecraft.client.resources.metadata.gui.GuiSpriteScaling;
import net.minecraft.data.AtlasIds;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3x2f;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiClipState;

/**
 * The GUI drawing context mod code works with: the frame's {@link GuiGraphicsExtractor} plus what the
 * mod's drawing engine needs on top of it.
 *
 * <ul>
 *   <li>{@link #pose()} is a full {@link PoseStack} kept in step with the vanilla 2D pose.</li>
 *   <li>The vanilla draws mod code issues go through here, so they follow the mod's pose and the
 *       mod's clip box, and keep the colour and filtering rules they had.</li>
 * </ul>
 */
public final class PhazeGraphics {
    /** How {@link #blit} samples: {@code TEXTURED} always nearest, {@code TEXTURED_OVERLAY} with the texture's own filter. */
    public enum Layer {
        TEXTURED,
        TEXTURED_OVERLAY
    }

    private static @Nullable PhazeGraphics last;

    private final GuiGraphicsExtractor vanilla;
    private final PhazePose pose;

    private PhazeGraphics(GuiGraphicsExtractor vanilla) {
        this.vanilla = vanilla;
        this.pose = new PhazePose(vanilla.pose());
    }

    /** The context for {@code extractor}; vanilla creates one extractor per frame, so the last one is kept. */
    public static PhazeGraphics of(GuiGraphicsExtractor extractor) {
        PhazeGraphics graphics = last;
        if (graphics == null || graphics.vanilla != extractor) last = graphics = new PhazeGraphics(extractor);
        return graphics;
    }

    public GuiGraphicsExtractor vanilla() {
        return vanilla;
    }

    public PoseStack pose() {
        pose.adopt();
        return pose;
    }

    public int guiWidth() {
        return vanilla.guiWidth();
    }

    public int guiHeight() {
        return vanilla.guiHeight();
    }

    /**
     * Scissor in GUI units under the current pose. Like the GL scissor it replaces, the box is shared with
     * {@code ScissorManager}: whoever set it last wins.
     */
    public void enableScissor(int x0, int y0, int x1, int y1) {
        syncPose();
        vanilla.enableScissor(x0, y0, x1, y1);
        applyVanillaScissor();
    }

    public void disableScissor() {
        vanilla.disableScissor();
        applyVanillaScissor();
    }

    private void applyVanillaScissor() {
        ScreenRectangle rectangle = vanilla.scissorStack.peek();
        if (rectangle == null) {
            GuiClipState.onDisable();
            return;
        }
        Window window = Minecraft.getInstance().getWindow();
        int scale = window.getGuiScale();
        double left = rectangle.left() * scale;
        double top = rectangle.top() * scale;
        double right = Math.min(rectangle.right() * scale, window.getWidth());
        double bottom = Math.min(rectangle.bottom() * scale, window.getHeight());
        GuiClipState.onBox((int) left, window.getHeight() - (int) bottom,
                Math.max(0, (int) (right - left)), Math.max(0, (int) (bottom - top)));
        GuiClipState.onEnable();
    }

    /** The mod's clip box in GUI units, rounded outward: the form vanilla elements take their scissor in. */
    public static @Nullable ScreenRectangle clipArea() {
        if (!GuiClipState.isEnabled()) return null;
        float scale = Minecraft.getInstance().getWindow().getGuiScale();
        float top = BatchedRectangle.getActiveFbHeight() - GuiClipState.boxY() - GuiClipState.boxHeight();
        int left = (int) Math.floor(GuiClipState.boxX() / scale);
        int right = (int) Math.ceil((GuiClipState.boxX() + GuiClipState.boxWidth()) / scale);
        int topUnits = (int) Math.floor(top / scale);
        int bottomUnits = (int) Math.ceil((top + GuiClipState.boxHeight()) / scale);
        return new ScreenRectangle(left, topUnits, Math.max(0, right - left), Math.max(0, bottomUnits - topUnits));
    }

    /** The vanilla scissor boxes taken off the frame's extractor while a capture is open. */
    record SuspendedScissors(Deque<ScreenRectangle> stack, List<ScreenRectangle> boxes) {
    }

    static @Nullable SuspendedScissors suspendScissors() {
        PhazeGraphics graphics = last;
        if (graphics == null || !PhazeGui.isExtracting()) return null;
        Deque<ScreenRectangle> stack = graphics.vanilla.scissorStack.stack;
        if (stack.isEmpty()) return null;
        SuspendedScissors suspended = new SuspendedScissors(stack, List.copyOf(stack));
        stack.clear();
        return suspended;
    }

    static void resumeScissors(@Nullable SuspendedScissors suspended) {
        if (suspended == null) return;
        suspended.stack().clear();
        suspended.stack().addAll(suspended.boxes());
    }

    private void syncPose() {
        pose.adopt();
        pose.sync();
    }

    /** Before a vanilla element: the mod's pose and clip box apply to it too. Returns whether {@link #end} has a clip to pop. */
    private boolean begin() {
        syncPose();
        ScreenRectangle clip = clipArea();
        if (clip == null) return false;
        vanilla.scissorStack.push(clip);
        return true;
    }

    private void end(boolean clipped) {
        if (clipped) vanilla.scissorStack.pop();
    }

    public void fill(int x0, int y0, int x1, int y1, int color) {
        boolean clipped = begin();
        try {
            vanilla.fill(x0, y0, x1, y1, color);
        } finally {
            end(clipped);
        }
    }

    public int drawString(Font font, @Nullable String text, int x, int y, int color) {
        return drawString(font, text, x, y, color, true);
    }

    /** Returns the x after the text, as the old {@code drawString} did. */
    public int drawString(Font font, @Nullable String text, int x, int y, int color, boolean shadow) {
        if (text == null) return 0;
        boolean clipped = begin();
        try {
            vanilla.text(font, text, x, y, textColor(color), shadow);
        } finally {
            end(clipped);
        }
        return x + font.width(text) + (shadow ? 1 : 0);
    }

    public int drawString(Font font, Component text, int x, int y, int color) {
        return drawString(font, text, x, y, color, true);
    }

    public int drawString(Font font, Component text, int x, int y, int color, boolean shadow) {
        return drawString(font, text.getVisualOrderText(), x, y, color, shadow);
    }

    public int drawString(Font font, FormattedCharSequence text, int x, int y, int color) {
        return drawString(font, text, x, y, color, true);
    }

    public int drawString(Font font, FormattedCharSequence text, int x, int y, int color, boolean shadow) {
        boolean clipped = begin();
        try {
            vanilla.text(font, text, x, y, textColor(color), shadow);
        } finally {
            end(clipped);
        }
        return x + font.width(text) + (shadow ? 1 : 0);
    }

    /** Text colors with an alpha below 4 are opaque, the rule {@code Font} applied before 1.21.6. */
    private static int textColor(int color) {
        return (color & 0xFC000000) == 0 ? color | 0xFF000000 : color;
    }

    public void blit(Layer layer, Identifier texture, int x, int y, float u, float v, int width, int height,
                     int textureWidth, int textureHeight) {
        blit(layer, texture, x, y, u, v, width, height, width, height, textureWidth, textureHeight, -1);
    }

    public void blit(Layer layer, Identifier texture, int x, int y, float u, float v, int width, int height,
                     int textureWidth, int textureHeight, int color) {
        blit(layer, texture, x, y, u, v, width, height, width, height, textureWidth, textureHeight, color);
    }

    public void blit(Layer layer, Identifier texture, int x, int y, float u, float v, int width, int height,
                     int regionWidth, int regionHeight, int textureWidth, int textureHeight) {
        blit(layer, texture, x, y, u, v, width, height, regionWidth, regionHeight, textureWidth, textureHeight, -1);
    }

    public void blit(Layer layer, Identifier textureId, int x, int y, float u, float v, int width, int height,
                     int regionWidth, int regionHeight, int textureWidth, int textureHeight, int color) {
        AbstractTexture texture = Minecraft.getInstance().getTextureManager().getTexture(textureId);
        GpuSampler sampler = texture.getSampler();
        if (layer == Layer.TEXTURED) {
            sampler = RenderSystem.getSamplerCache().getSampler(sampler.getAddressModeU(), sampler.getAddressModeV(),
                    FilterMode.NEAREST, FilterMode.NEAREST, false);
        }
        boolean clipped = begin();
        try {
            vanilla.guiRenderState.addGuiElement(new BlitRenderState(RenderPipelines.GUI_TEXTURED,
                    TextureSetup.singleTexture(texture.getTextureView(), sampler), new Matrix3x2f(vanilla.pose()),
                    x, y, x + width, y + height,
                    u / textureWidth, (u + regionWidth) / textureWidth, v / textureHeight, (v + regionHeight) / textureHeight,
                    color, vanilla.scissorStack.peek()));
        } finally {
            end(clipped);
        }
    }

    public void blitSprite(Layer layer, Identifier sprite, int x, int y, int width, int height) {
        boolean clipped = begin();
        try {
            vanilla.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, width, height);
        } finally {
            end(clipped);
        }
    }

    public void blitSprite(Layer layer, Identifier sprite, int x, int y, int width, int height, int color) {
        boolean clipped = begin();
        try {
            vanilla.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, x, y, width, height, color);
        } finally {
            end(clipped);
        }
    }

    public void blitSprite(Layer layer, Identifier sprite, int spriteWidth, int spriteHeight, int textureX, int textureY,
                           int x, int y, int width, int height) {
        boolean clipped = begin();
        try {
            vanilla.blitSprite(RenderPipelines.GUI_TEXTURED, sprite, spriteWidth, spriteHeight, textureX, textureY, x, y, width, height);
        } finally {
            end(clipped);
        }
    }

    /** Whether the GUI sprite is drawn stretched, rather than tiled or nine-sliced by its resource pack metadata. */
    public static boolean isStretchedSprite(Identifier sprite) {
        TextureAtlasSprite atlasSprite = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.GUI).getSprite(sprite);
        return atlasSprite.contents().getAdditionalMetadata(GuiMetadataSection.TYPE).orElse(GuiMetadataSection.DEFAULT).scaling()
                instanceof GuiSpriteScaling.Stretch;
    }

    /** Adds a picture-in-picture element, built for the current pose and clip box (null when nothing clips). */
    public void pictureInPicture(BiFunction<Matrix3x2f, ScreenRectangle, PictureInPictureRenderState> picture) {
        boolean clipped = begin();
        try {
            vanilla.guiRenderState.addPicturesInPictureState(picture.apply(new Matrix3x2f(vanilla.pose()), vanilla.scissorStack.peek()));
        } finally {
            end(clipped);
        }
    }

    public void renderItem(ItemStack stack, int x, int y) {
        boolean clipped = begin();
        try {
            vanilla.item(stack, x, y);
        } finally {
            end(clipped);
        }
    }

    public void renderItemDecorations(Font font, ItemStack stack, int x, int y) {
        boolean clipped = begin();
        try {
            vanilla.itemDecorations(font, stack, x, y);
        } finally {
            end(clipped);
        }
    }

    public void renderItemDecorations(Font font, ItemStack stack, int x, int y, @Nullable String countText) {
        boolean clipped = begin();
        try {
            vanilla.itemDecorations(font, stack, x, y, countText);
        } finally {
            end(clipped);
        }
    }
}
