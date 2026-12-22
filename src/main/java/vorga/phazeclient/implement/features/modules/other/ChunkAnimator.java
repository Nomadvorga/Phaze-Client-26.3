package vorga.phazeclient.implement.features.modules.other;

import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.ChunkPos;
import vorga.phazeclient.api.feature.module.Module;
import vorga.phazeclient.api.feature.module.ModuleCategory;
import vorga.phazeclient.api.feature.module.setting.implement.SectionSetting;
import vorga.phazeclient.api.feature.module.setting.implement.SelectSetting;
import vorga.phazeclient.api.feature.module.setting.implement.ValueSetting;
import vorga.phazeclient.base.util.animation.Interpolation;
import vorga.phazeclient.base.util.animation.Interpolations;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Optional;
import java.util.concurrent.ConcurrentLinkedQueue;

public final class ChunkAnimator extends Module {
    private static final ChunkAnimator INSTANCE = new ChunkAnimator();

    private static final int MAX_TRACKED = 100_000;
    private static final long NONE = Long.MIN_VALUE;
    private static final long PENDING = Long.MAX_VALUE;
    private static final int EVENT_LOAD = 0, EVENT_UNLOAD = 1, EVENT_RESET = 2, EVENT_FORGET_STARTED = 3;

    private record ColumnEvent(int type, long key) {
    }

    private final ConcurrentLinkedQueue<ColumnEvent> events = new ConcurrentLinkedQueue<>();

    private final Long2LongOpenHashMap columns = new Long2LongOpenHashMap();
    private int pendingCount;
    private long lastStartMs;

    private int frameMode;
    private boolean frameIdle = true;
    private boolean frameActive;
    private long frameNow;
    private long frameTotal = 1L;
    private int frameDistance;
    private Interpolation frameCurve = Interpolations.LINEAR;
    private final float[] frameDirection = new float[3];
    private int frameId;

    private final float[] regionColumnValues = new float[64];

    public final SectionSetting generalSection = new SectionSetting("General");
    public final ValueSetting duration = new ValueSetting(
            "Duration",
            "Animation length in milliseconds. Lower = snappier."
    ).range(100, 5000).step(50).setValue(600);
    public final SelectSetting animationType = new SelectSetting(
            "Animation Type",
            "How chunks enter view. Top/Bottom/Side slide chunks in from a direction. Fade dissolves chunks via alpha (Sodium only). Scale grows each section out from its centre (Sodium only - shader patch required)."
    ).value("Top", "Bottom", "Side", "Fade", "Scale").selected("Bottom");
    public final ValueSetting distance = new ValueSetting(
            "Distance",
            "How many blocks chunks travel before reaching their final position."
    ).range(8, 256).step(1).setValue(64)
            .visible(() -> !animationType.isSelected("Fade")
                    && !animationType.isSelected("Scale"));
    public final SelectSetting directionSide = new SelectSetting(
            "Side",
            "Cardinal direction chunks slide in from when Animation Type is Side."
    ).value("North", "South", "East", "West").selected("South")
            .visible(() -> animationType.isSelected("Side"));
    public final SelectSetting easing = new SelectSetting(
            "Easing",
            "Easing curve for the slide. Decelerate gives a soft landing; Bounce / Elastic add an overshoot."
    ).value(Interpolations.getAllNames()).selected("Decelerate")
            .visible(() -> !animationType.isSelected("Fade")
                    && !animationType.isSelected("Scale"));

    private ChunkAnimator() {
        super("chunk_animator", "World Animator", ModuleCategory.OTHER);
        columns.defaultReturnValue(NONE);
        duration.setFullWidth(true);
        distance.setFullWidth(true);
        animationType.setFullWidth(true);
        directionSide.setFullWidth(true);
        easing.setFullWidth(true);
        setup(generalSection, duration, distance, animationType, directionSide, easing);

        ClientChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            if (isEnabled()) events.add(new ColumnEvent(EVENT_LOAD, chunk.getPos().pack()));
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((world, chunk) ->
                events.add(new ColumnEvent(EVENT_UNLOAD, chunk.getPos().pack())));
    }

    public static ChunkAnimator getInstance() {
        return INSTANCE;
    }

    @Override
    public String getDescription() {
        return "Animates loaded chunks sliding smoothly into place from below or from a chosen direction";
    }

    public void writeAnimationDirection(float[] out) {
        if (out == null || out.length < 3) return;
        if (animationType.isSelected("Fade") || animationType.isSelected("Scale")) {
            out[0] = 0.0F; out[1] = 0.0F; out[2] = 0.0F;
            return;
        }
        if (animationType.isSelected("Top")) {
            out[0] = 0.0F; out[1] = 1.0F; out[2] = 0.0F;
            return;
        }
        if (animationType.isSelected("Side")) {
            String side = directionSide.getSelected();
            if ("North".equalsIgnoreCase(side)) {
                out[0] = 0.0F; out[1] = 0.0F; out[2] = -1.0F;
                return;
            }
            if ("South".equalsIgnoreCase(side)) {
                out[0] = 0.0F; out[1] = 0.0F; out[2] = 1.0F;
                return;
            }
            if ("East".equalsIgnoreCase(side)) {
                out[0] = 1.0F; out[1] = 0.0F; out[2] = 0.0F;
                return;
            }
            if ("West".equalsIgnoreCase(side)) {
                out[0] = -1.0F; out[1] = 0.0F; out[2] = 0.0F;
                return;
            }
        }
        out[0] = 0.0F; out[1] = -1.0F; out[2] = 0.0F;
    }

    public void beginFrame() {
        frameId++;
        applyEvents();
        boolean enabled = isEnabled();
        frameMode = !enabled ? 0 : animationType.isSelected("Fade") ? 2 : animationType.isSelected("Scale") ? 3 : 1;
        frameNow = System.currentTimeMillis();
        frameTotal = Math.max(1L, (long) duration.getInt());
        frameDistance = distance.getInt();
        frameCurve = Interpolations.getByName(easing.getSelected());
        writeAnimationDirection(frameDirection);
        frameActive = enabled && lastStartMs != 0L && frameNow - lastStartMs <= (long) duration.getInt();
        frameIdle = !enabled || (pendingCount == 0 && !frameActive);
        if (columns.size() - pendingCount >= MAX_TRACKED) {
            long cutoff = frameNow - 2L * frameTotal;
            columns.values().removeIf(start -> start < cutoff);
        }
    }

    private void applyEvents() {
        ColumnEvent event;
        while ((event = events.poll()) != null) {
            switch (event.type()) {
                case EVENT_LOAD -> {
                    if (columns.put(event.key(), PENDING) != PENDING) pendingCount++;
                }
                case EVENT_UNLOAD -> {
                    if (columns.remove(event.key()) == PENDING) pendingCount--;
                }
                case EVENT_RESET -> {
                    columns.clear();
                    pendingCount = 0;
                }
                default -> columns.values().removeIf(start -> start != PENDING);
            }
        }
    }

    private float columnValue(long key) {
        long start = columns.get(key);
        if (start == NONE) return 0.0F;
        if (start == PENDING) {
            columns.put(key, frameNow);
            pendingCount--;
            lastStartMs = frameNow;
            return frameMode == 1 ? (float) frameDistance : 1.0F;
        }
        long elapsed = frameNow - start;
        if (elapsed >= frameTotal) return 0.0F;
        if (frameMode == 1) return offsetMagnitude(frameDistance, elapsed, frameTotal, frameCurve);
        return 1.0F - (float) elapsed / (float) frameTotal;
    }

    static float offsetMagnitude(int distance, long elapsedMs, long durationMs, Interpolation curve) {
        long total = Math.max(1L, durationMs);
        if (elapsedMs >= total) return 0.0F;
        if (elapsedMs <= 0L) return (float) distance;
        double progress = (double) elapsedMs / (double) total;
        return (float) Math.max(0.0, distance * (1.0 - curve.interpolate(progress)));
    }

    public boolean isColumnAnimating(BlockPos position) {
        if (frameIdle || position == null) return false;
        long start = columns.get(ChunkPos.pack(position.getX() >> 4, position.getZ() >> 4));
        if (start == PENDING) return true;
        if (start != NONE && frameNow - start < frameTotal) return true;
        return frameActive;
    }

    public boolean needsSectionUpdate() {
        return !frameIdle;
    }

    public int getAnimationModeIndex() {
        return frameMode;
    }

    public boolean writeRegionSectionAnimation(int regionOriginBlockX, int regionOriginBlockZ,
                                               int[] drawableSlots, int drawableCount, float[] out) {
        if (frameIdle) return false;
        int regionChunkX = regionOriginBlockX >> 4;
        int regionChunkZ = regionOriginBlockZ >> 4;
        float[] values = regionColumnValues;
        long known = 0L;
        boolean animating = false;
        for (int i = 0; i < drawableCount; i++) {
            int slot = drawableSlots[i] & 0xFF;
            int column = slot >> 2;
            long bit = 1L << column;
            if ((known & bit) == 0L) {
                known |= bit;
                values[column] = columnValue(ChunkPos.pack(regionChunkX + (column >> 3), regionChunkZ + (column & 7)));
            }
            float value = values[column];
            if (value == 0.0F) continue;
            if (!animating) {
                animating = true;
                Arrays.fill(out, 0, 256, 0.0F);
            }
            out[slot] = value;
        }
        return animating;
    }

    public static final int GLOBALS_BYTES = 16;

    private static final Identifier VANILLA_TERRAIN_VSH = Identifier.withDefaultNamespace("shaders/core/terrain.vsh");
    private static final float SLIDE_STEPS_PER_BLOCK = 256.0F;

    private volatile boolean vanillaTerrainShaderPatched;

    public void putGlobals(ByteBuffer out) {
        int mode = frameMode;
        if (mode == 0) {
            out.putFloat(0.0F).putFloat(0.0F).putFloat(0.0F).putFloat(0.0F);
            return;
        }
        out.putFloat(frameDirection[0]).putFloat(frameDirection[1]).putFloat(frameDirection[2]).putFloat(mode);
    }

    public int frameId() {
        return frameId;
    }

    public float[] frameDirection() {
        return frameDirection;
    }

    public void onResourcesReloaded(ResourceManager manager) {
        boolean patched = false;
        try {
            Optional<Resource> resource = manager.getResource(VANILLA_TERRAIN_VSH);
            if (resource.isPresent()) {
                try (BufferedReader reader = resource.get().openAsReader()) {
                    patched = reader.lines().anyMatch(line -> line.contains("PhazeChunkAnim"));
                }
            }
        } catch (IOException | RuntimeException ignored) {
        }
        vanillaTerrainShaderPatched = patched;
    }

    public float packVanillaVisibility(BlockPos origin, float visibility) {
        if (frameIdle || frameMode != 1 || !vanillaTerrainShaderPatched) return visibility;
        float magnitude = columnValue(ChunkPos.pack(origin.getX() >> 4, origin.getZ() >> 4));
        if (magnitude <= 0.0F) return visibility;
        float steps = Math.round(magnitude * SLIDE_STEPS_PER_BLOCK);
        return steps * 2.0F + Math.clamp(visibility, 0.0F, 1.0F);
    }

    @Override
    public String getIcon() {
        return "chunk_animator.png";
    }

    @Override
    public float getIconSize() {
        return 21.0F;
    }

    public void resetTracker() {
        events.add(new ColumnEvent(EVENT_RESET, 0L));
    }

    public void onF3AReload() {
        events.add(new ColumnEvent(EVENT_FORGET_STARTED, 0L));
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        int playerChunkX = mc.player.chunkPosition().x();
        int playerChunkZ = mc.player.chunkPosition().z();
        int viewDistance = mc.options.renderDistance().get() + 1;
        for (int dx = -viewDistance; dx <= viewDistance; dx++) {
            for (int dz = -viewDistance; dz <= viewDistance; dz++) {
                int cx = playerChunkX + dx;
                int cz = playerChunkZ + dz;
                if (mc.level.getChunk(cx, cz, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false) != null) {
                    events.add(new ColumnEvent(EVENT_LOAD, ChunkPos.pack(cx, cz)));
                }
            }
        }
    }
}
