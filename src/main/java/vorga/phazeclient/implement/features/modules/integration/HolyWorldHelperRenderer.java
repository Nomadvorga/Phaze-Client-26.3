package vorga.phazeclient.implement.features.modules.integration;


import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.BufferBuilder;
import net.minecraft.client.DeltaTracker;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.BlockGetter;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import vorga.phazeclient.api.system.render.Render3DUtil;
import vorga.phazeclient.api.system.render.WorldOverlayRenderer;

import java.lang.ref.WeakReference;
import java.util.HashSet;
import java.util.Set;

public final class HolyWorldHelperRenderer {
    private static final float TRAP_RADIUS = 3.5F;
    private static final float TRAP_SHELL_THICKNESS = 1.0F;
    private static final Face[] FACES = Face.values();
    private static final Geometry TRAP_GEOMETRY = createTrapGeometry();
    private static final Geometry UNDERGROUND_GEOMETRY = createUndergroundGeometry();
    private static final Geometry SMALL_CUBE_GEOMETRY = createCubeGeometry(3.0F);
    private static final Geometry STUN_CUBE_GEOMETRY = createCubeGeometry(30.0F);
    private static final BlockPos.MutableBlockPos GROUND_SCAN_POS = new BlockPos.MutableBlockPos();
    private static final Matrix3f IDENTITY_NORMAL = new Matrix3f();
    private static final Vector3f EDGE_NORMAL = new Vector3f();
    private static WeakReference<BlockGetter> cachedGroundWorld = new WeakReference<>(null);
    private static long cachedGroundTick = Long.MIN_VALUE;
    private static int cachedGroundMinX;
    private static int cachedGroundMaxX;
    private static int cachedGroundMinZ;
    private static int cachedGroundMaxZ;
    private static int cachedGroundStartY;
    private static boolean cachedAboveGround;

    private HolyWorldHelperRenderer() {
    }

    public static void render(PoseStack matrices, Vec3 cameraPos, DeltaTracker tickCounter) {
        HolyWorldHelper module = HolyWorldHelper.getInstance();
        if (!module.isEnabled()) return;
        Minecraft client = Minecraft.getInstance();
        if (client == null || client.player == null) {
            return;
        }

        HolyWorldHelper.HighlightType type = module.getHighlightType();
        if (type == HolyWorldHelper.HighlightType.NONE) return;

        var playerBlock = client.player.blockPosition();
        float centerX = (float) (playerBlock.getX() + 0.5 - cameraPos.x);
        float centerY = (float) (playerBlock.getY() + 1.0 - cameraPos.y);
        float centerZ = (float) (playerBlock.getZ() + 0.5 - cameraPos.z);
        int color = module.resolveBoxColor();
        float fillOpacity = module.fillOpacity.getValue() / 100.0F;
        switch (type) {
            case TRAP -> drawGeometry(matrices, SMALL_CUBE_GEOMETRY, centerX, centerY + 0.5F, centerZ, color, fillOpacity);
            case JAKES_LAMP -> drawJakesLamp(matrices, centerX, (float) (playerBlock.getY() + 0.05 - cameraPos.y),
                    centerZ, color, fillOpacity);
            case STUN -> drawGeometry(matrices, STUN_CUBE_GEOMETRY, centerX, centerY, centerZ, color, fillOpacity);
            case EXPLOSIVE_TRAP -> {
                if (client.level != null && isAtLeastTwoBlocksAboveGround(client.level,
                        client.player.getBoundingBox(), client.level.getGameTime())) {
                    drawGeometry(matrices, TRAP_GEOMETRY, centerX, centerY, centerZ + 0.5F, color, fillOpacity);
                } else {
                    drawGeometry(matrices, UNDERGROUND_GEOMETRY, centerX, centerY, centerZ + 0.5F, color, fillOpacity);
                }
            }
            case NONE -> { }
        }
    }

    private static boolean[][][] createTrapShell() {
        boolean[][][] shell = new boolean[8][7][7];
        for (int y = 0; y < 8; y++) {
            for (int z = 0; z < 7; z++) {
                for (int x = 0; x < 7; x++) {
                    float dx = x - 3.0F;
                    float dy = y - 3.5F;
                    float dz = z - 3.0F;
                    float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                    shell[y][z][x] = distance <= TRAP_RADIUS && distance >= TRAP_RADIUS - TRAP_SHELL_THICKNESS;
                }
            }
        }
        return shell;
    }

    private static boolean[][][] createUndergroundTrap() {
        String[][] layers = {
                {
                        "1122222211", "1122322111", "14......21", "2.......5.", "5........2",
                        "2........2", "2.......62", "2.......21", "22...5221.", ".1222621.."
                },
                {
                        "..222255..", ".6257526..", "68......2.", "2.......52", "5........2",
                        "2........2", "2.......62", "2.......2.", "21...952..", "..22222..."
                },
                {
                        "..2555....", ".665..555.", "2.......52", "5........6", "2........6",
                        "2........2", "6.......22", "2.......22", "2.....562.", ".2222226.."
                },
                {
                        ".55.......", "55........", "5........5", ".........5", "5........5",
                        "5........6", "........55", "5.......55", "5......55.", "55555555.."
                }
        };
        boolean[][][] shape = new boolean[4][10][10];
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 10; z++) {
                for (int x = 0; x < 10; x++) {
                    shape[y][z][x] = layers[y][z].charAt(x) != '.';
                }
            }
        }
        return shape;
    }

    private static Geometry createCubeGeometry(float size) {
        FloatArrayList faces = new FloatArrayList(6 * 12);
        Set<Edge> edges = new HashSet<>(12);
        float halfSize = size * 0.5F;
        for (Face face : FACES) {
            addGeometryFace(faces, edges, -halfSize, -halfSize, -halfSize, halfSize, halfSize, halfSize, face);
        }
        return Geometry.of(faces, edges);
    }

    private static Geometry createTrapGeometry() {
        boolean[][][] shell = createTrapShell();
        FloatArrayList faces = new FloatArrayList(256 * 12);
        Set<Edge> edges = new HashSet<>(512);
        for (int y = 0; y < 8; y++) {
            for (int z = 0; z < 7; z++) {
                for (int x = 0; x < 7; x++) {
                    if (!shell[y][z][x]) continue;
                    float x1 = x - 3.5F;
                    float y1 = y - 4.0F;
                    float z1 = z - 3.5F;
                    for (Face face : FACES) {
                        if (isOutsideTrap(x + face.dx, y + face.dy, z + face.dz)) {
                            addGeometryFace(faces, edges, x1, y1, z1, x1 + 1.0F, y1 + 1.0F, z1 + 1.0F, face);
                        }
                    }
                }
            }
        }
        return Geometry.of(faces, edges);
    }

    private static Geometry createUndergroundGeometry() {
        boolean[][][] underground = createUndergroundTrap();
        FloatArrayList faces = new FloatArrayList(512 * 12);
        Set<Edge> edges = new HashSet<>(1024);
        for (int y = 0; y < 4; y++) {
            for (int z = 0; z < 10; z++) {
                for (int x = 0; x < 10; x++) {
                    if (!underground[y][z][x]) continue;
                    float x1 = x - 5.0F;
                    float y1 = y - 2.0F;
                    float z1 = z - 5.0F;
                    for (Face face : FACES) {
                        int nx = x + face.dx;
                        int ny = y + face.dy;
                        int nz = z + face.dz;
                        if (ny < 0 || ny >= 4 || nz < 0 || nz >= 10 || nx < 0 || nx >= 10
                                || !underground[ny][nz][nx]) {
                            addGeometryFace(faces, edges, x1, y1, z1, x1 + 1.0F, y1 + 1.0F, z1 + 1.0F, face);
                        }
                    }
                }
            }
        }
        addGeometryFace(faces, edges, -5.0F, -2.01F, -5.0F, 5.0F, -2.0F, 5.0F, Face.UP);
        return Geometry.of(faces, edges);
    }

    static boolean isAtLeastTwoBlocksAboveGround(BlockGetter world, AABB box, long worldTick) {
        int minX = Mth.floor(box.minX + 0.001);
        int maxX = Mth.floor(box.maxX - 0.001);
        int minZ = Mth.floor(box.minZ + 0.001);
        int maxZ = Mth.floor(box.maxZ - 0.001);
        int startY = Mth.floor(box.minY) - 1;
        boolean sameWorld = cachedGroundWorld.refersTo(world);
        if (sameWorld
                && cachedGroundTick == worldTick
                && cachedGroundMinX == minX && cachedGroundMaxX == maxX
                && cachedGroundMinZ == minZ && cachedGroundMaxZ == maxZ
                && cachedGroundStartY == startY) {
            return cachedAboveGround;
        }

        boolean above = true;
        int bottomY = world.getMinY();
        scan:
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                for (int y = startY; y >= bottomY; y--) {
                    GROUND_SCAN_POS.set(x, y, z);
                    var shape = world.getBlockState(GROUND_SCAN_POS).getCollisionShape(world, GROUND_SCAN_POS);
                    if (!shape.isEmpty()) {
                        double surface = y + shape.max(Direction.Axis.Y);
                        if (box.minY - surface < 2.0) {
                            above = false;
                            break scan;
                        }
                        break;
                    }
                }
            }
        }
        if (!sameWorld) cachedGroundWorld = new WeakReference<>(world);
        cachedGroundTick = worldTick;
        cachedGroundMinX = minX;
        cachedGroundMaxX = maxX;
        cachedGroundMinZ = minZ;
        cachedGroundMaxZ = maxZ;
        cachedGroundStartY = startY;
        cachedAboveGround = above;
        return cachedAboveGround;
    }

    private static void drawJakesLamp(PoseStack matrices, float centerX, float centerY, float centerZ, int color, float fillOpacity) {
        float radius = 7.5F;
        int fillColor = (Math.round(fillOpacity * 255.0F) << 24) | (color & 0x00FFFFFF);
        Render3DUtil.drawFlatGlowDisc(matrices, centerX, centerY, centerZ, radius, fillColor,
                color & 0x00FFFFFF, 64, true);
        Render3DUtil.drawThickFlatRing(matrices, centerX, centerY, centerZ, radius,
                0.20F, color, 64, true);
    }

    private static void drawGeometry(PoseStack matrices, Geometry geometry, float offsetX, float offsetY, float offsetZ,
                                     int color, float fillOpacity) {
        PoseStack.Pose entry = matrices.last();
        Matrix4f matrix = entry.pose();
        boolean identity = (matrix.properties() & Matrix4f.PROPERTY_IDENTITY) != 0;
        float fillAlpha = (color >>> 24) / 255.0F * fillOpacity;
        if (fillAlpha > 0.0F) {
            BufferBuilder fill = WorldOverlayRenderer.quads(true);
            int packed = (int) (fillAlpha * 255.0F) << 24 | (color & 0x00FFFFFF);
            float[] xyz = geometry.faces;
            if (identity) {
                for (int i = 0; i < xyz.length; i += 3) {
                    fill.addVertex(xyz[i] + offsetX, xyz[i + 1] + offsetY, xyz[i + 2] + offsetZ).setColor(packed);
                }
            } else {
                for (int i = 0; i < xyz.length; i += 3) {
                    fill.addVertex(matrix, xyz[i] + offsetX, xyz[i + 1] + offsetY, xyz[i + 2] + offsetZ).setColor(packed);
                }
            }
        }

        BufferBuilder outline = WorldOverlayRenderer.lines(true);
        if (identity && entry.normal().equals(IDENTITY_NORMAL)) {
            for (Edge e : geometry.edges) {
                outline.addVertex(e.startX + offsetX, e.startY + offsetY, e.startZ + offsetZ)
                        .setColor(color).setNormal(e.normalX, e.normalY, e.normalZ).setLineWidth(2.0F);
                outline.addVertex(e.endX + offsetX, e.endY + offsetY, e.endZ + offsetZ)
                        .setColor(color).setNormal(e.normalX, e.normalY, e.normalZ).setLineWidth(2.0F);
            }
        } else {
            for (Edge edge : geometry.edges) addLine(outline, entry, edge, offsetX, offsetY, offsetZ, color);
        }
    }

    private static boolean isOutsideTrap(int x, int y, int z) {
        float dx = x - 3.0F;
        float dy = y - 3.5F;
        float dz = z - 3.0F;
        return Math.sqrt(dx * dx + dy * dy + dz * dz) > TRAP_RADIUS;
    }

    private static void addGeometryFace(FloatArrayList faces, Set<Edge> edges, float x1, float y1, float z1,
                                        float x2, float y2, float z2, Face face) {
        switch (face) {
            case DOWN -> addQuad(faces, edges, x1, y1, z1, x1, y1, z2, x2, y1, z2, x2, y1, z1);
            case UP -> addQuad(faces, edges, x1, y2, z1, x2, y2, z1, x2, y2, z2, x1, y2, z2);
            case NORTH -> addQuad(faces, edges, x1, y1, z1, x2, y1, z1, x2, y2, z1, x1, y2, z1);
            case SOUTH -> addQuad(faces, edges, x1, y1, z2, x1, y2, z2, x2, y2, z2, x2, y1, z2);
            case WEST -> addQuad(faces, edges, x1, y1, z1, x1, y2, z1, x1, y2, z2, x1, y1, z2);
            case EAST -> addQuad(faces, edges, x2, y1, z1, x2, y1, z2, x2, y2, z2, x2, y2, z1);
        }
    }

    private static void addQuad(FloatArrayList faces, Set<Edge> edges,
                                float ax, float ay, float az, float bx, float by, float bz,
                                float cx, float cy, float cz, float dx, float dy, float dz) {
        // Pack each visible face in the same order as its boundary edges, once when building the mesh.
        faces.add(ax); faces.add(ay); faces.add(az);
        faces.add(bx); faces.add(by); faces.add(bz);
        faces.add(cx); faces.add(cy); faces.add(cz);
        faces.add(dx); faces.add(dy); faces.add(dz);
        edges.add(Edge.of(ax, ay, az, bx, by, bz));
        edges.add(Edge.of(bx, by, bz, cx, cy, cz));
        edges.add(Edge.of(cx, cy, cz, dx, dy, dz));
        edges.add(Edge.of(dx, dy, dz, ax, ay, az));
    }

    private static void addLine(BufferBuilder buffer, PoseStack.Pose entry, Edge edge,
                                float offsetX, float offsetY, float offsetZ, int color) {
        Matrix4f matrix = entry.pose();
        Vector3f normal = entry.transformNormal(edge.normalX, edge.normalY, edge.normalZ, EDGE_NORMAL);
        buffer.addVertex(matrix, edge.startX + offsetX, edge.startY + offsetY, edge.startZ + offsetZ)
                .setColor(color).setNormal(normal.x, normal.y, normal.z).setLineWidth(2.0F);
        buffer.addVertex(matrix, edge.endX + offsetX, edge.endY + offsetY, edge.endZ + offsetZ)
                .setColor(color).setNormal(normal.x, normal.y, normal.z).setLineWidth(2.0F);
    }

    private record Geometry(float[] faces, Edge[] edges) {
        private static Geometry of(FloatArrayList faces, Set<Edge> edges) {
            return new Geometry(faces.toFloatArray(), edges.toArray(Edge[]::new));
        }
    }

    private record Edge(float startX, float startY, float startZ, float endX, float endY, float endZ,
                        float normalX, float normalY, float normalZ) {
        private static Edge of(float firstX, float firstY, float firstZ, float secondX, float secondY, float secondZ) {
            if (compare(firstX, firstY, firstZ, secondX, secondY, secondZ) > 0) {
                float swapX = firstX;
                float swapY = firstY;
                float swapZ = firstZ;
                firstX = secondX;
                firstY = secondY;
                firstZ = secondZ;
                secondX = swapX;
                secondY = swapY;
                secondZ = swapZ;
            }
            float dx = secondX - firstX;
            float dy = secondY - firstY;
            float dz = secondZ - firstZ;
            float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            float normalX = length == 0.0F ? 0.0F : dx / length;
            float normalY = length == 0.0F ? 1.0F : dy / length;
            float normalZ = length == 0.0F ? 0.0F : dz / length;
            return new Edge(firstX, firstY, firstZ, secondX, secondY, secondZ, normalX, normalY, normalZ);
        }

        private static int compare(float firstX, float firstY, float firstZ, float secondX, float secondY, float secondZ) {
            int x = Float.compare(firstX, secondX);
            if (x != 0) return x;
            int y = Float.compare(firstY, secondY);
            return y != 0 ? y : Float.compare(firstZ, secondZ);
        }
    }

    private enum Face {
        DOWN(0, -1, 0), UP(0, 1, 0), NORTH(0, 0, -1), SOUTH(0, 0, 1), WEST(-1, 0, 0), EAST(1, 0, 0);

        private final int dx;
        private final int dy;
        private final int dz;

        Face(int dx, int dy, int dz) {
            this.dx = dx;
            this.dy = dy;
            this.dz = dz;
        }

    }
}
