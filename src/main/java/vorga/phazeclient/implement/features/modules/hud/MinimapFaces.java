package vorga.phazeclient.implement.features.modules.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.resources.Identifier;

import java.util.Map;
import java.util.WeakHashMap;

/** The front UVs of the current game model, including resource-pack and variant textures. */
final class MinimapFaces {
    private final Map<ModelPart, Region> regions = new WeakHashMap<>();
    private final Map<LivingEntity, Face> faces = new WeakHashMap<>();
    private static final int GRID = 4096;

    void clear() {
        faces.clear();
        regions.clear();
    }

    record Face(Identifier texture, Region region, int age) {
        void draw(PhazeGraphics context, int size, int alpha) {
            float scale = size * .2f;
            context.pose().scale(scale, scale, 1);
            context.blit(PhazeGraphics.Layer.TEXTURED, texture, -4, -4, region.u, region.v,
                    8, 8, region.width, region.height, GRID, GRID, (alpha << 24) | 0xFFFFFF);
        }
    }

    Face get(Minecraft client, LivingEntity entity) {
        Face face = faces.get(entity);
        if (face != null && entity.tickCount - face.age < 20) return face;
        if (!(client.getEntityRenderDispatcher().getRenderer(entity) instanceof LivingEntityRenderer<?, ?, ?> renderer)) return null;
        Region region = regions.computeIfAbsent(renderer.getModel().root(), Region::find);
        if (region.width == 0) return null;
        face = new Face(texture(renderer, entity), region, entity.tickCount);
        faces.put(entity, face);
        return face;
    }

    @SuppressWarnings("unchecked")
    private static <T extends LivingEntity, S extends LivingEntityRenderState> Identifier texture(
            LivingEntityRenderer<T, S, ?> renderer, LivingEntity entity) {
        // The dispatcher selected this renderer for this entity. No 3D model or shadow pass.
        S state = renderer.createRenderState();
        renderer.extractRenderState((T) entity, state, 1);
        return renderer.getTextureLocation(state);
    }

    private record Region(int u, int v, int width, int height) {
        static Region find(ModelPart root) {
            // Prefer a head over smaller snout/hat parts. Some fish and slimes only have a body.
            Region[] best = {new Region(0, 0, 0, 0)};
            int[] rank = {0};
            root.visit(new PoseStack(), (matrix, path, index, cube) -> {
                int priority = path.endsWith("/head") ? 3 : path.endsWith("/body") || path.endsWith("/cube") ? 2 : 1;
                if (priority < rank[0]) return;
                for (var side : cube.polygons) {
                    if (side.normal().z() > -.99f) continue;
                    float u0 = 1, v0 = 1, u1 = 0, v1 = 0;
                    for (var vertex : side.vertices()) {
                        u0 = Math.min(u0, vertex.u());
                        v0 = Math.min(v0, vertex.v());
                        u1 = Math.max(u1, vertex.u());
                        v1 = Math.max(v1, vertex.v());
                    }
                    int w = Math.round((u1 - u0) * GRID), h = Math.round((v1 - v0) * GRID);
                    if (w <= 0 || h <= 0 || (priority == rank[0] && w * h <= best[0].width * best[0].height)) continue;
                    best[0] = new Region(Math.round(u0 * GRID), Math.round(v0 * GRID), w, h);
                    rank[0] = priority;
                }
            });
            return best[0];
        }
    }
}
