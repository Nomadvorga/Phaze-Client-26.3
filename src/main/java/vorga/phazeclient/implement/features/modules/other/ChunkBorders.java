package vorga.phazeclient.implement.features.modules.other;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.ColorSetting;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ChunkBorders extends Module {
    private static final ChunkBorders INSTANCE = new ChunkBorders();

    // 1. Grid Category (matches media_1791988561884_3f54c295.png)
    public final ValueSetting gridSize = new ValueSetting("Grid Size", "Size of grid cells in blocks (1x1 to 5x5)")
            .range(1.0f, 5.0f).step(1.0f).setValue(1.0f);
    public final ValueSetting gridThickness = new ValueSetting("Line Thickness", "Thickness of chunk grid lines")
            .range(1.0f, 5.0f).step(1.0f).setValue(1.0f);
    public final ColorSetting gridColor = new ColorSetting("Grid Color", "Color of the chunk grid lines")
            .value(0xFFFFFF00); // Vanilla default yellow (#ffffff00)

    public final SectionSetting gridGroup = new SectionSetting("Grid");
    public final BooleanSetting gridEnabled = new BooleanSetting("Grid", "Enable chunk grid lines").setValue(true);

    // 2. Inner Corners Category (matches media_1791988671896_21c52917.png)
    public final ValueSetting innerThickness = new ValueSetting("Line Thickness", "Thickness of inner chunk corner lines")
            .range(1.0f, 5.0f).step(1.0f).setValue(1.0f);
    public final ColorSetting innerColor = new ColorSetting("Inner Chunk Corner Color", "Color of inner chunk corners and sub-chunk frames")
            .value(0xFF0000FF); // Blue (#ff0000ff)

    public final SectionSetting innerCornersGroup = new SectionSetting("Inner Corners");
    public final BooleanSetting innerEnabled = new BooleanSetting("Inner Corners", "Enable inner chunk corners").setValue(true);

    // 3. Outer Corners Category (matches media_1791988743968_84b415d0.png)
    public final ValueSetting outerThickness = new ValueSetting("Line Thickness", "Thickness of outer chunk corner lines")
            .range(1.0f, 5.0f).step(1.0f).setValue(5.0f);
    public final ColorSetting outerColor = new ColorSetting("Outer Chunk Corner Color", "Color of outer neighboring chunk corners")
            .value(0xFFFF0000); // Red (#ffff0000)

    public final SectionSetting outerCornersGroup = new SectionSetting("Outer Corners");
    public final BooleanSetting outerEnabled = new BooleanSetting("Outer Corners", "Enable outer chunk corners").setValue(true);

    private final List<Vec3> lineEnds = new ArrayList<>();
    private final IntArrayList lineColors = new IntArrayList();
    private final FloatArrayList lineWidths = new FloatArrayList();
    private final long[] linesKey = new long[14];
    private final long[] keyScratch = new long[14];
    private boolean linesValid;

    private ChunkBorders() {
        super("chunk_borders", "Toggle Chunk Borders", ModuleCategory.OTHER);
        innerColor.setFullWidth(true);
        outerColor.setFullWidth(true);
        setup(
                gridGroup, gridEnabled, gridSize, gridThickness, gridColor,
                innerCornersGroup, innerEnabled, innerThickness, innerColor,
                outerCornersGroup, outerEnabled, outerThickness, outerColor
        );
    }

    public static ChunkBorders getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Customizable Lunar-style chunk boundaries with grid, inner corners, and outer corners";
    }

    @Override
    public String getIcon() {
        return "block_overlay.png";
    }

    public void renderCustomChunkBorders() {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;

        try {
            Entity cameraEntity = client.getCameraEntity();
            if (cameraEntity == null) cameraEntity = client.player;

            int bottomY = client.level.getMinY();
            int topY = client.level.getMaxY() + 1;

            ChunkPos chunkPos = cameraEntity.chunkPosition();
            int minBlockX = chunkPos.getMinBlockX();
            int minBlockZ = chunkPos.getMinBlockZ();

            // The lines only change with the chunk or a setting; the gizmos have to be emitted every frame.
            long[] key = keyScratch;
            key[0] = minBlockX;
            key[1] = minBlockZ;
            key[2] = bottomY;
            key[3] = topY;
            key[4] = outerEnabled.isValue() ? 1L : 0L;
            key[5] = Float.floatToIntBits(outerThickness.getValue());
            key[6] = outerColor.getColor();
            key[7] = gridEnabled.isValue() ? 1L : 0L;
            key[8] = Float.floatToIntBits(gridThickness.getValue());
            key[9] = gridColor.getColor();
            key[10] = Float.floatToIntBits(gridSize.getValue());
            key[11] = innerEnabled.isValue() ? 1L : 0L;
            key[12] = Float.floatToIntBits(innerThickness.getValue());
            key[13] = innerColor.getColor();
            if (!linesValid || !Arrays.equals(key, linesKey)) {
                linesValid = false;
                lineEnds.clear();
                lineColors.clear();
                lineWidths.clear();
                buildLines(minBlockX, minBlockZ, bottomY, topY);
                System.arraycopy(key, 0, linesKey, 0, key.length);
                linesValid = true;
            }
            for (int i = 0, lines = lineColors.size(); i < lines; i++) {
                Gizmos.line(lineEnds.get(i * 2), lineEnds.get(i * 2 + 1), lineColors.getInt(i), lineWidths.getFloat(i));
            }
        } catch (Throwable ignored) {
            // Failsafe: rendering chunk borders must never crash the game client
        }
    }

    private void buildLines(int minBlockX, int minBlockZ, int bottomY, int topY) {

        // 1. Outer Corners (red vertical lines at 3x3 chunk boundaries around the player)
        if (outerEnabled.isValue()) {
            float thick = outerThickness.getValue();
            int col = opaque(outerColor.getColor());

            for (int x = -16; x <= 32; x += 16) {
                for (int z = -16; z <= 32; z += 16) {
                    if (innerEnabled.isValue() && (x == 0 || x == 16) && (z == 0 || z == 16)) {
                        continue;
                    }
                    line(minBlockX + x, bottomY, minBlockZ + z, minBlockX + x, topY, minBlockZ + z, col, thick);
                }
            }
        }

        // 2. Grid (yellow vertical lines along X and Z boundaries + horizontal rings at each block level)
        if (gridEnabled.isValue()) {
            float thick = gridThickness.getValue();
            int col = opaque(gridColor.getColor());

            int step = Math.max(1, (int) gridSize.getValue());

            // Vertical lines along X (at Z = 0 and Z = 16)
            for (int x = step; x < 16; x += step) {
                line(minBlockX + x, bottomY, minBlockZ, minBlockX + x, topY, minBlockZ, col, thick);
                line(minBlockX + x, bottomY, minBlockZ + 16, minBlockX + x, topY, minBlockZ + 16, col, thick);
            }

            // Vertical lines along Z (at X = 0 and X = 16)
            for (int z = step; z < 16; z += step) {
                line(minBlockX, bottomY, minBlockZ + z, minBlockX, topY, minBlockZ + z, col, thick);
                line(minBlockX + 16, bottomY, minBlockZ + z, minBlockX + 16, topY, minBlockZ + z, col, thick);
            }

            // Horizontal perimeter rings
            for (int y = bottomY; y <= topY; y += step) {
                ring(minBlockX, y, minBlockZ, col, thick);
            }
        }

        // 3. Inner Corners (blue corners of current chunk + 16x16 sub-chunk horizontal frames)
        if (innerEnabled.isValue()) {
            float thick = innerThickness.getValue();
            int col = opaque(innerColor.getColor());

            // 4 corners of current chunk
            for (int x = 0; x <= 16; x += 16) {
                for (int z = 0; z <= 16; z += 16) {
                    line(minBlockX + x, bottomY, minBlockZ + z, minBlockX + x, topY, minBlockZ + z, col, thick);
                }
            }

            // 16-block sub-chunk horizontal frames
            for (int y = bottomY; y <= topY; y += 16) {
                ring(minBlockX, y, minBlockZ, col, thick);
            }
        }
    }

    // Gizmo lines blend when alpha is below 255; the borders have always been drawn opaque.
    private static int opaque(int color) {
        return color | 0xFF000000;
    }

    private void line(int x0, int y0, int z0, int x1, int y1, int z1, int color, float width) {
        lineEnds.add(new Vec3(x0, y0, z0));
        lineEnds.add(new Vec3(x1, y1, z1));
        lineColors.add(color);
        lineWidths.add(width);
    }

    private void ring(int minX, int y, int minZ, int color, float width) {
        line(minX, y, minZ, minX, y, minZ + 16, color, width);
        line(minX, y, minZ + 16, minX + 16, y, minZ + 16, color, width);
        line(minX + 16, y, minZ + 16, minX + 16, y, minZ, color, width);
        line(minX + 16, y, minZ, minX, y, minZ, color, width);
    }
}
