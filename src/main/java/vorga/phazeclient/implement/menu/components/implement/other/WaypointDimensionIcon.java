package vorga.phazeclient.implement.menu.components.implement.other;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.data.AtlasIds;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import net.minecraft.resources.Identifier;
import vorga.phazeclient.api.system.hud.HudRoundedContour;
import vorga.phazeclient.api.system.shape.batched.BatchedRectangle;
import vorga.phazeclient.api.system.shape.batched.GuiBatch;
import vorga.phazeclient.implement.menu.MenuStyle;

final class WaypointDimensionIcon {
    static final float SIZE = 9.0F;
    private static final float RADIUS = 1.8F;
    private static final Identifier GRASS_SIDE = Identifier.withDefaultNamespace("block/grass_block_side");
    private static final Identifier GRASS_OVERLAY = Identifier.withDefaultNamespace("block/grass_block_side_overlay");
    private static final Identifier NETHERRACK = Identifier.withDefaultNamespace("block/netherrack");
    private static final Identifier END_STONE = Identifier.withDefaultNamespace("block/end_stone");

    private WaypointDimensionIcon() {}

    static void draw(PhazeGraphics context, String value, float iconX, float iconY, float opacity) {
        Minecraft client = Minecraft.getInstance();
        TextureAtlas atlas = client.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        Identifier texture = switch (value) {
            case "minecraft:the_nether" -> NETHERRACK;
            case "minecraft:the_end" -> END_STONE;
            default -> GRASS_SIDE;
        };
        Matrix3x2fc matrix = context.vanilla().pose();
        float scale = (float) client.getWindow().getGuiScale();
        HudRoundedContour contour = HudRoundedContour.get(SIZE, SIZE,
                RADIUS, (float) Math.hypot(matrix.m00(), matrix.m01()) * scale,
                (float) Math.hypot(matrix.m10(), matrix.m11()) * scale);
        BatchedRectangle.flushIfBatching();
        GuiBatch.use(context);
        TextureSetup textures = TextureSetup.singleTexture(atlas.getTextureView(), atlas.getSampler());
        dimensionSprite(context, atlas.getSprite(texture), textures, contour, iconX, iconY,
                MenuStyle.withAlpha(0xFFFFFFFF, opacity));
        if (texture.equals(GRASS_SIDE)) {
            int tint = client.getBlockColors().getTintSource(Blocks.GRASS_BLOCK.defaultBlockState(), 0).color(Blocks.GRASS_BLOCK.defaultBlockState());
            dimensionSprite(context, atlas.getSprite(GRASS_OVERLAY), textures, contour, iconX, iconY,
                    MenuStyle.withAlpha(tint | 0xFF000000, opacity));
        }
    }

    private static void dimensionSprite(PhazeGraphics context, TextureAtlasSprite sprite, TextureSetup textures,
                                        HudRoundedContour contour, float x, float y, int color) {
        context.vanilla().guiRenderState.addGuiElement(new DimensionSpriteState(new Matrix3x2f(context.vanilla().pose()),
                context.vanilla().scissorStack.peek(), sprite, textures, contour, x, y, color));
    }

    private record DimensionSpriteState(Matrix3x2f pose, ScreenRectangle scissorArea, TextureAtlasSprite sprite,
                                         TextureSetup textureSetup, HudRoundedContour contour,
                                         float x, float y, int color) implements GuiElementRenderState {
        @Override public RenderPipeline pipeline() { return RenderPipelines.GUI_TEXTURED; }

        @Override public ScreenRectangle bounds() {
            float margin = 1.0F / Math.min(contour.scaleX, contour.scaleY);
            int left = (int) Math.floor(x - margin), top = (int) Math.floor(y - margin);
            ScreenRectangle bounds = new ScreenRectangle(left, top,
                    (int) Math.ceil(x + contour.width + margin) - left,
                    (int) Math.ceil(y + contour.height + margin) - top).transformMaxBounds(pose);
            return scissorArea == null ? bounds : scissorArea.intersection(bounds);
        }

        @Override public void buildVertices(VertexConsumer vertices) {
            int clear = color & 0x00FFFFFF;
            for (int i = 0; i < contour.points() - 1; i++) {
                float x0 = contour.innerX(i), x1 = contour.innerX(i + 1);
                float y0 = contour.innerY(i), y1 = contour.innerY(i + 1);
                float ox0 = contour.outerX(i), ox1 = contour.outerX(i + 1);
                float oy0 = contour.outerY(i), oy1 = contour.outerY(i + 1);
                vertex(vertices, x0, y0, color);
                vertex(vertices, x0, contour.height - y0, color);
                vertex(vertices, x1, contour.height - y1, color);
                vertex(vertices, x1, y1, color);
                vertex(vertices, x0, y0, color);
                vertex(vertices, x1, y1, color);
                vertex(vertices, ox1, oy1, clear);
                vertex(vertices, ox0, oy0, clear);
                vertex(vertices, x1, contour.height - y1, color);
                vertex(vertices, x0, contour.height - y0, color);
                vertex(vertices, ox0, contour.height - oy0, clear);
                vertex(vertices, ox1, contour.height - oy1, clear);
                if (i == 0 || i == contour.points() - 2) {
                    int edge = i == 0 ? i : i + 1;
                    float edgeX = contour.innerX(edge), edgeY = contour.innerY(edge);
                    float outerX = contour.outerX(edge);
                    boolean left = i == 0;
                    float firstX = left ? outerX : edgeX, secondX = left ? edgeX : outerX;
                    int firstColor = left ? clear : color, secondColor = left ? color : clear;
                    vertex(vertices, firstX, edgeY, firstColor);
                    vertex(vertices, firstX, contour.height - edgeY, firstColor);
                    vertex(vertices, secondX, contour.height - edgeY, secondColor);
                    vertex(vertices, secondX, edgeY, secondColor);
                }
            }
        }

        private void vertex(VertexConsumer vertices, float localX, float localY, int tint) {
            float u = Math.max(0.0F, Math.min(1.0F, localX / SIZE));
            float v = Math.max(0.0F, Math.min(1.0F, localY / SIZE));
            vertices.addVertexWith2DPose(pose, x + localX, y + localY)
                    .setUv(sprite.getU0() + (sprite.getU1() - sprite.getU0()) * u,
                            sprite.getV0() + (sprite.getV1() - sprite.getV0()) * v).setColor(tint);
        }
    }
}
