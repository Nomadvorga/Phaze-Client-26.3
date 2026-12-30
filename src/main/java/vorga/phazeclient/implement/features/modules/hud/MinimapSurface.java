package vorga.phazeclient.implement.features.modules.hud;

import vorga.phazeclient.api.system.hud.HudGui;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.mojang.renderpearl.api.vertex.VertexFormatElement;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.Identifier;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import org.joml.Matrix3x2f;

import java.lang.ref.WeakReference;
import java.util.Arrays;

/** Small rolling cache of the top surfaces of client-loaded chunks, owned by the client thread. */
final class MinimapSurface {
    private static final Identifier TEXTURE = Identifier.fromNamespaceAndPath("phaze", "dynamic/minimap");
    private static final int UNKNOWN = 0xFF151821;
    private static final int SIDE = 512;
    // Spare chunks hide the update boundary during fast travel, including diagonal turns.
    private static final int LOOKAHEAD = 2;
    private static final int MAX_NEW = 24;
    private static final int PREFETCH_PER_TICK = 4;
    private static final long SAMPLE_NANOS = 1_100_000L;
    private final Tile[] tiles = new Tile[32 * 32];
    private final int[] dirty = new int[32];
    private final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
    private WeakReference<ClientLevel> worldRef = new WeakReference<>(null);
    private DynamicTexture texture;
    private java.nio.ByteBuffer uploadScratch;
    private int tick, centerX, centerZ, coverage, refreshCursor;
    private double previousX, previousZ;
    private boolean pending;

    /** Map coordinates are relative to the centre. Screen Y points towards positive world Z at zero rotation. */
    record View(int width, int height, double x, double z, double zoom, double cos, double sin,
                boolean circle, int border, int color) {
        double projectX(double dx, double dz) { return (dx * cos - dz * sin) * zoom; }
        double projectY(double dx, double dz) { return (dx * sin + dz * cos) * zoom; }
        // Coarse tick filter only. Leave a chunk for interpolation and panning before the next tick.
        double markerRangeSquared() {
            double radius = (circle ? width : Math.hypot(width, height)) / (2 * zoom) + 16;
            return radius * radius;
        }
        double extent(double dx, double dy, double inset) {
            double rx = Math.max(1, width * .5 - inset), ry = Math.max(1, height * .5 - inset);
            return circle ? Math.hypot(dx, dy) / rx : Math.max(Math.abs(dx) / rx, Math.abs(dy) / ry);
        }
    }

    // Alternate sides of each square so a partially loaded ring does not sweep from top to bottom.
    private static final int[] ORDER = buildOrder();

    private static int[] buildOrder() {
        int[] order = new int[31 * 31];
        int n = 1;
        for (int r = 1; r <= 15; r++) {
            for (int k = 0; k < 2 * r; k++) {
                int d = (k & 1) == 0 ? k / 2 : -(k + 1) / 2;
                order[n++] = (d << 16) | (r & 65535);
                order[n++] = (-d << 16) | (-r & 65535);
                order[n++] = (r << 16) | (-d & 65535);
                order[n++] = (-r << 16) | (d & 65535);
            }
        }
        return order;
    }

    private static final class Tile {
        final int[] colors = new int[256];
        int x, z, updated;
        boolean ready;
    }

    private static int index(int x, int z) { return (z & 31) * 32 + (x & 31); }

    void reset(Minecraft client) {
        if (uploadScratch != null) { org.lwjgl.system.MemoryUtil.memFree(uploadScratch); uploadScratch = null; }
        boolean resident = texture != null;
        texture = null;
        worldRef.clear();
        Arrays.fill(tiles, null);
        Arrays.fill(dirty, 0);
        pending = false;
        tick = centerX = centerZ = coverage = refreshCursor = 0;
        previousX = previousZ = 0;
        if (resident) client.getTextureManager().release(TEXTURE);
    }

    private static int radius(View view) {
        double span = view.circle ? view.width : Math.hypot(view.width, view.height);
        // The 384-wide full map is always north-up.
        if (view.width == 384) span = view.width;
        return (int) Math.ceil(span / (32 * view.zoom));
    }

    void update(Minecraft client, View view) {
        ClientLevel world = client.level;
        if (worldRef.get() != world) {
            reset(client);
            worldRef = new WeakReference<>(world);
        }
        if (world == null) return;
        if (texture == null) {
            texture = new DynamicTexture(() -> "Phaze terrain", SIDE, SIDE, false);
            texture.getPixels().fillRect(0, 0, SIDE, SIDE, UNKNOWN);
            client.getTextureManager().register(TEXTURE, texture);
            texture.upload();
        }
        tick++;
        int lastX = centerX, lastZ = centerZ;
        centerX = Mth.floor(view.x) >> 4;
        centerZ = Mth.floor(view.z) >> 4;
        int range = radius(view);
        int visibleSide = 2 * range + 1;
        coverage = Math.min(15, range + LOOKAHEAD);
        double mx = view.x - previousX, mz = view.z - previousZ;
        boolean fast = mx * mx + mz * mz > .25;
        previousX = view.x;
        previousZ = view.z;
        long deadline = System.nanoTime() + SAMPLE_NANOS;
        int sampled = 0;
        // Fill holes before touching old tiles. Invalidate aliased slots even after the budget runs out.
        int side = coverage * 2 + 1;
        int forwardX = Integer.compare(centerX, lastX), forwardZ = Integer.compare(centerZ, lastZ);
        for (int i = 0; i < side * side; i++) {
            int offset = ORDER[i];
            int dx = offset >> 16, dz = (short) offset;
            // Visit the leading edge first when crossing a chunk boundary.
            int x = centerX + (forwardX != 0 ? forwardX * dz : dx);
            int z = centerZ + (forwardX != 0 ? dx : forwardZ < 0 ? -dz : dz);
            int slot = index(x, z);
            Tile tile = tiles[slot];
            if (tile != null && tile.ready && (tile.x != x || tile.z != z)) clear(tile);
            // Spread the off-screen strip over several ticks instead of sampling it all at once.
            if (sampled >= MAX_NEW || (i >= visibleSide * visibleSide && sampled >= PREFETCH_PER_TICK)) continue;
            LevelChunk chunk = world.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
            if (chunk == null) {
                if (tile != null && tile.ready) clear(tile);
            } else if (tile == null || !tile.ready) {
                if (tile == null) tiles[slot] = tile = new Tile();
                sample(world, chunk, tile, x, z);
                if (++sampled >= 2 && System.nanoTime() >= deadline) sampled = MAX_NEW;
            }
        }
        // Keep refreshing visible terrain while the lookahead fills. Only revisit blocks in the
        // current viewport's bounding square, even when the atlas covers a wider rotation.
        if (sampled >= MAX_NEW || (fast && (sampled > 0 || (tick & 1) != 0))) return;
        double sin = Math.abs(view.sin), cos = Math.abs(view.cos);
        double span = view.circle ? view.width : Math.max(view.width * cos + view.height * sin,
                view.height * cos + view.width * sin);
        int radius = (int) Math.ceil(span / (32 * view.zoom));
        int diameter = radius * 2 + 1, count = diameter * diameter;
        int refresh = fast ? 1 : Math.min(4, MAX_NEW - sampled);
        for (int i = 0; i < count && refresh > 0; i++) {
            // 37 is coprime to all supported diameters. Resume where the last pass stopped.
            refreshCursor = (refreshCursor + 37) % count;
            int dx = refreshCursor % diameter - radius, dz = refreshCursor / diameter - radius;
            int x = centerX + dx, z = centerZ + dz;
            Tile tile = tiles[index(x, z)];
            if (tile == null || !tile.ready || tick - tile.updated < 8 + (dx * dx + dz * dz) / 2) continue;
            if (System.nanoTime() >= deadline) break;
            LevelChunk chunk = world.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
            if (chunk != null) sample(world, chunk, tile, x, z);
            refresh--;
        }
    }

    private void clear(Tile tile) {
        tile.ready = false;
        texture.getPixels().fillRect((tile.x & 31) << 4, (tile.z & 31) << 4, 16, 16, UNKNOWN);
        markDirty(tile.x, tile.z);
    }

    private void markDirty(int x, int z) {
        dirty[z & 31] |= 1 << (x & 31);
        pending = true;
    }

    private void sample(ClientLevel world, LevelChunk chunk, Tile tile, int cx, int cz) {
        boolean changed = !tile.ready;
        tile.x = cx;
        tile.z = cz;
        tile.updated = tick;
        tile.ready = true;
        int bottom = world.getMinY();
        LevelChunk north = world.getChunkSource().getChunk(cx, cz - 1, ChunkStatus.FULL, false);
        for (int x = cx << 4; x < (cx << 4) + 16; x++) {
            int last = north == null ? chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, 0)
                    : north.getHeight(Heightmap.Types.MOTION_BLOCKING, x, 15);
            for (int z = cz << 4; z < (cz << 4) + 16; z++) {
                int y = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                int offset = (z & 15) * 16 + (x & 15);
                int color = y < bottom ? UNKNOWN : terrain(world, chunk, x, y, z, bottom, y - last);
                changed |= tile.colors[offset] != color;
                tile.colors[offset] = color;
                last = y;
            }
        }
        if (!changed) return;
        int left = (cx & 31) << 4, top = (cz & 31) << 4;
        NativeImage image = texture.getPixels();
        for (int i = 0; i < 256; i++) image.setPixel(left + (i & 15), top + (i >> 4), tile.colors[i]);
        markDirty(cx, cz);
    }

    private int terrain(ClientLevel world, LevelChunk chunk, int x, int y, int z, int bottom, int slope) {
        int surfaceY = y;
        var section = chunk.getSection(chunk.getSectionIndex(y));
        var state = section.getBlockState(x & 15, y & 15, z & 15);
        MapColor surface = state.getMapColor(world, cursor.set(x, y, z));
        int water = 0, tint = 0;
        // Read the column directly. The client need not have the ocean-floor heightmap.
        while (true) {
            if (state.getFluidState().is(FluidTags.WATER)) {
                if (water++ == 0) tint = section.getNoiseBiome((x & 15) >> 2, (y & 15) >> 2, (z & 15) >> 2).value().getWaterColor();
            } else if (surface != MapColor.NONE) break;
            if (y <= bottom || surfaceY - y >= 24) break;
            if ((--y & 15) == 15) section = chunk.getSection(chunk.getSectionIndex(y));
            state = section.getBlockState(x & 15, y & 15, z & 15);
            surface = state.getMapColor(world, cursor.set(x, y, z));
        }
        if (water > 0) {
            int deep = ARGB.srgbLerp(.46f, tint | 0xFF000000, 0xFF193762);
            int bed = surface == MapColor.NONE || surface == MapColor.WATER ? deep : surface.col | 0xFF000000;
            int shallow = ARGB.srgbLerp(.47f, bed, tint | 0xFF000000);
            return ARGB.srgbLerp(water / (water + 5f), shallow, deep);
        }
        if (surface == MapColor.NONE) return UNKNOWN;
        int rgb = surface.col;
        if (surface == MapColor.GRASS || surface == MapColor.PLANT) {
            var biome = section.getNoiseBiome((x & 15) >> 2, (y & 15) >> 2, (z & 15) >> 2).value();
            rgb = surface == MapColor.GRASS ? biome.getGrassColor(x, z) : biome.getFoliageColor();
        }
        int light = 222 + Mth.clamp(slope * 18, -54, 33);
        return ARGB.srgbLerp(light / 255f, 0xFF000000, 0xFF000000 | rgb);
    }

    private void uploadChanges() {
        if (!pending) return;
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        for (int row = 0; row < dirty.length; row++) {
            int bits = dirty[row];
            while (bits != 0) {
                int first = Integer.numberOfTrailingZeros(bits);
                int length = Integer.numberOfTrailingZeros(~(bits >>> first));
                int x = first * 16, y = row * 16;
                int width = length * 16;
                if (uploadScratch == null) uploadScratch = org.lwjgl.system.MemoryUtil.memAlloc(SIDE * 16 * 4);
                var source = texture.getPixels().getPixelBytes();
                uploadScratch.clear();
                for (int scan = 0; scan < 16; scan++) {
                    int start = ((y + scan) * SIDE + x) * 4;
                    uploadScratch.put(source.slice(start, width * 4));
                }
                uploadScratch.flip();
                encoder.writeToTexture(texture.getTexture(), uploadScratch, 0, 0, x, y, width, 16);
                bits &= ~((-1 >>> (32 - length)) << first);
            }
            dirty[row] = 0;
        }
        pending = false;
    }

    void draw(PhazeGraphics context, Minecraft client, View view) {
        if (worldRef.get() != client.level || texture == null) return;
        int range = radius(view);
        // A teleport or a full-map pan can happen between client ticks. Never sample an aliased slot.
        if (Math.abs((Mth.floor(view.x) >> 4) - centerX) + range > coverage
                || Math.abs((Mth.floor(view.z) >> 4) - centerZ) + range > coverage) update(client, view);
        var pose = HudGui.pose(context);
        var box = new ScreenRectangle(0, 0, view.width, view.height).transformMaxBounds(pose);
        var clip = HudGui.clip(context);
        if (clip != null && (box = clip.intersection(box)) == null) return;
        uploadChanges();
        var atlas = TextureSetup.singleTexture(texture.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
        HudGui.submit(context, new Layer(pose, clip, box, atlas, view, view.width / 2, view.height / 2,
                view.color, view.circle, view.border));
    }

    static void symbol(PhazeGraphics context, float radius, int color, boolean triangle) {
        // Leave room for edge coverage when the symbol falls between screen pixels.
        int half = Mth.ceil(radius) + 1;
        var pose = HudGui.pose(context);
        var clip = HudGui.clip(context);
        var box = new ScreenRectangle(-half, -half, half * 2, half * 2).transformMaxBounds(pose);
        if (clip != null && (box = clip.intersection(box)) == null) return;
        HudGui.submit(context, new Layer(pose, clip, box, TextureSetup.noTexture(), null, half, half,
                color, !triangle, Math.round(radius * 100)));
    }

    // Reuse the two short-pair attributes for local coordinates and shape parameters.
    private static final RenderPipeline TERRAIN = HudGui.MINIMAP, SYMBOL = HudGui.MINIMAP_SYMBOL;

    // A single quad for either map shape, including the rim, or for a marker.
    private record Layer(Matrix3x2f pose, ScreenRectangle scissorArea, ScreenRectangle bounds, TextureSetup textureSetup,
                         View view, int halfW, int halfH, int color, boolean circle, int borderOrRadius)
            implements GuiElementRenderState {
        @Override public RenderPipeline pipeline() { return view == null ? SYMBOL : TERRAIN; }

        @Override public void buildVertices(VertexConsumer out) {
            vertex(out, halfW, halfH);
            vertex(out, halfW, -halfH);
            vertex(out, -halfW, -halfH);
            vertex(out, -halfW, halfH);
        }

        private void vertex(VertexConsumer out, int x, int y) {
            float u = 0, v = 0;
            if (view != null) {
                // Keep the rolling atlas fixed in world space, even across its wrap boundary.
                u = (float) ((view.x % SIDE + (x * view.cos + y * view.sin) / view.zoom) / SIDE);
                v = (float) ((view.z % SIDE + (y * view.cos - x * view.sin) / view.zoom) / SIDE);
                HudGui.vertex(out, pose, x + halfW, y + halfH);
            } else HudGui.vertex(out, pose, x, y);
            out.setColor(color).setUv(u, v).setUv1(x, y).setUv2(circle ? 1 : 0, borderOrRadius);
        }
    }
}
