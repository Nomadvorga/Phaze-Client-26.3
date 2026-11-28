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

/**
 * Animates freshly-uploaded chunks sliding into their original position.
 * Distance is measured from each section's final position, not the player.
 * The offset is applied on the GPU side without touching any chunk
 * geometry, builder thread, or render-section state: in vanilla's terrain
 * shader ({@link vorga.phazeclient.mixins.WorldRendererChunkAnimatorMixin}),
 * in Sodium's
 * ({@link vorga.phazeclient.mixins.sodium.DefaultChunkRendererChunkAnimatorMixin})
 * and in the terrain programs Iris builds for a shader pack.
 *
 * <p>Animation state is keyed by {@link ChunkPos#pack(int, int)} so
 * all sections in one column share a timestamp and retain their spacing.
 * Only fresh chunk-load events start a column animation; returning to the
 * camera frustum cannot replay it, even after lazy timestamp eviction.
 *
 * <p>The easing dropdown reuses the shared {@link Interpolations}
 * curves so the dropdown stays consistent with the other Phaze
 * animation modules. {@code Decelerate} is the default - it lands
 * the chunk with a soft stop, which reads more like vanilla chunk
 * fade than the original Forge Chunk Animator's bouncy
 * back-easing.
 */
public final class ChunkAnimator extends Module {
    private static final ChunkAnimator INSTANCE = new ChunkAnimator();

    /** Cap on started columns kept after their animation; reaching it evicts the long finished ones. */
    private static final int MAX_TRACKED = 100_000;
    private static final long NONE = Long.MIN_VALUE;
    private static final long PENDING = Long.MAX_VALUE;
    private static final int EVENT_LOAD = 0, EVENT_UNLOAD = 1, EVENT_RESET = 2, EVENT_FORGET_STARTED = 3;

    private record ColumnEvent(int type, long key) {
    }

    /**
     * Chunk events can arrive on another thread than the one that renders, so they queue here and
     * {@link #beginFrame} applies them. Everything else in this class is render thread only.
     */
    private final ConcurrentLinkedQueue<ColumnEvent> events = new ConcurrentLinkedQueue<>();

    /**
     * Per column ({@link ChunkPos#pack(int, int)}): {@link #PENDING} from its chunk-load event until it is
     * first drawn, then the time its animation started. Only a load event makes a column pending, so
     * returning to the camera frustum cannot replay the animation.
     */
    private final Long2LongOpenHashMap columns = new Long2LongOpenHashMap();
    private int pendingCount;
    /** Start time of the newest animation: once Duration has passed since, none is running. */
    private long lastStartMs;

    // Settings and clock as of beginFrame, so the per-section paths read fields only.
    private int frameMode;
    private boolean frameIdle = true;
    private boolean frameActive;
    private long frameNow;
    private long frameTotal = 1L;
    private int frameDistance;
    private Interpolation frameCurve = Interpolations.LINEAR;
    private final float[] frameDirection = new float[3];
    private int frameId;

    /** Values of the 8 x 8 columns of the region being written. */
    private final float[] regionColumnValues = new float[64];

    public final SectionSetting generalSection = new SectionSetting("General");
    public final ValueSetting duration = new ValueSetting(
            "Duration",
            "Animation length in milliseconds. Lower = snappier."
    ).range(100, 5000).step(50).setValue(600);
    /**
     * Direction the animation enters from. {@code Bottom} reproduces
     * the classic "chunks rise up out of the ground" effect: each
     * section first appears {@code distance} blocks below its real
     * position and slides up to land. {@code Side} routes the entry
     * along the chosen cardinal direction instead - chunks slide in
     * horizontally from {@link #directionSide}. {@code Fade} skips
     * spatial movement entirely and dissolves each section in via a
     * per-fragment Bayer-dither alpha discard - the easing dropdown
     * has no effect under Fade because progress is intentionally
     * linear (the dither pattern is what hides the linearity).
     *
     * <p>Declared BEFORE the dependent settings ({@link #distance},
     * {@link #easing}) because their visibility predicates close over
     * this field; Java's "no forward reference" rule for instance
     * field initialisers means the predicate captures the actual
     * field reference, so the field must already exist when the
     * lambda is compiled into the initialiser.
     */
    public final SelectSetting animationType = new SelectSetting(
            "Animation Type",
            "How chunks enter view. Top/Bottom/Side slide chunks in from a direction. Fade dissolves chunks via alpha (Sodium only). Scale grows each section out from its centre (Sodium only - shader patch required)."
    ).value("Top", "Bottom", "Side", "Fade", "Scale").selected("Bottom");
    public final ValueSetting distance = new ValueSetting(
            "Distance",
            "How many blocks chunks travel before reaching their final position."
    ).range(8, 256).step(1).setValue(64)
            // No spatial travel under Fade (alpha-only) or Scale (the
            // section grows from its centre, no translation involved).
            .visible(() -> !animationType.isSelected("Fade")
                    && !animationType.isSelected("Scale"));
    /**
     * Cardinal direction for {@link #animationType} = {@code Side}.
     * Hidden when the type is {@code Bottom} via the visibility
     * supplier so the operator only sees the side picker when it
     * actually applies. Mapping to world axes follows Minecraft
     * conventions: North = -Z, South = +Z, East = +X, West = -X;
     * the offset places each chunk on that side of its final
     * position so the slide-in lands at the home cell.
     */
    public final SelectSetting directionSide = new SelectSetting(
            "Side",
            "Cardinal direction chunks slide in from when Animation Type is Side."
    ).value("North", "South", "East", "West").selected("South")
            .visible(() -> animationType.isSelected("Side"));
    public final SelectSetting easing = new SelectSetting(
            "Easing",
            "Easing curve for the slide. Decelerate gives a soft landing; Bounce / Elastic add an overshoot."
    ).value(Interpolations.getAllNames()).selected("Decelerate")
            // Fade is a pure-alpha dissolve and Scale is a pure-size
            // grow, both driven by linear progress through
            // {@link #duration}. Neither has a spatial slide curve to
            // shape, so the easing dropdown would be misleading.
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

        // Only a chunk that just arrived animates; a column loaded again later starts over.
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

    /**
     * Fills {@code out[0..2]} with the unit-length axis the animation
     * enters along. The vector points from the section's <em>final</em>
     * world position toward where it visually <em>starts</em>; in other
     * words, multiplying the per-section offset magnitude by this
     * vector and adding to the position gives the section's apparent
     * location at that frame.
     *
     * <ul>
     *   <li>{@code Top}:    {@code (0, +1, 0)} - sections start
     *       above their final position and fall down (the original
     *       "chunks dropping from sky" feel).</li>
     *   <li>{@code Bottom}: {@code (0, -1, 0)} - sections start
     *       below their final position and rise up.</li>
     *   <li>{@code Side / North}: {@code (0, 0, -1)} - sections start
     *       to the north (more negative Z) and slide south.</li>
     *   <li>{@code Side / South}: {@code (0, 0, +1)}.</li>
     *   <li>{@code Side / East}:  {@code (+1, 0, 0)}.</li>
     *   <li>{@code Side / West}:  {@code (-1, 0, 0)}.</li>
     * </ul>
     *
     * <p>Caller-provided buffer keeps this hot-path call allocation-
     * free; render-thread uses are expected to keep a single
     * reusable {@code float[3]}. Unknown / disabled selections fall
     * back to {@code Bottom} so a corrupted config can't crash the
     * renderer.
     */
    public void writeAnimationDirection(float[] out) {
        if (out == null || out.length < 3) return;
        // Fade is a pure-alpha effect and Scale is a pure-size grow,
        // neither has a spatial slide component. The vanilla /
        // Iris-fallback offset path needs an identity direction (the
        // magnitude is also clamped to 0 below in
        // {@link #getYOffset}). Emitting {@code (0,1,0)} here would
        // be harmless because magnitude is 0 anyway, but a true
        // zero vector makes the intent obvious in profiler traces
        // and ensures any downstream multiplication is a guaranteed
        // no-op even if a caller forgets the magnitude=0 check.
        if (animationType.isSelected("Fade") || animationType.isSelected("Scale")) {
            out[0] = 0.0F; out[1] = 0.0F; out[2] = 0.0F;
            return;
        }
        if (animationType.isSelected("Top")) {
            // Top: chunks first appear above their final position and
            // fall downward as the offset magnitude eases to zero.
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
            // unknown side -> fall through to Bottom default
        }
        // Bottom (default): chunks first appear below their final
        // position and slide upward as the offset magnitude eases
        // to zero.
        out[0] = 0.0F; out[1] = -1.0F; out[2] = 0.0F;
    }

    /** Once per frame, before the level is extracted. */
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

    /**
     * How far the column's animation still has to go, starting it if the column is pending: slide blocks in
     * the slide modes, {@code 1 - progress} in Fade and Scale, 0 at rest.
     */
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

    /** Whether containers in this column stay hidden: its animation is due or running, or any other still runs. */
    public boolean isColumnAnimating(BlockPos position) {
        if (frameIdle || position == null) return false;
        long start = columns.get(ChunkPos.pack(position.getX() >> 4, position.getZ() >> 4));
        if (start == PENDING) return true;
        if (start != NONE && frameNow - start < frameTotal) return true;
        return frameActive;
    }

    /** True while a column waits for its first draw or is still moving; nothing needs per-section data otherwise. */
    public boolean needsSectionUpdate() {
        return !frameIdle;
    }

    /** 0 off, 1 slide, 2 fade, 3 scale. */
    public int getAnimationModeIndex() {
        return frameMode;
    }

    /**
     * Sodium path: the value of every drawn section of one region, indexed by Sodium's section index
     * ({@code x << 5 | z << 2 | y}), in the form {@link #columnValue} gives. Returns false, leaving
     * {@code out} untouched, when the whole region is at rest.
     */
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

    /** Size of the {@code vec4 PhazeChunkAnim} member the mod appends to vanilla's {@code Globals} block. */
    public static final int GLOBALS_BYTES = 16;

    private static final Identifier VANILLA_TERRAIN_VSH = Identifier.withDefaultNamespace("shaders/core/terrain.vsh");
    private static final float SLIDE_STEPS_PER_BLOCK = 256.0F;

    private volatile boolean vanillaTerrainShaderPatched;

    /** Writes {@code PhazeChunkAnim}: xyz = slide direction, w = {@link #getAnimationModeIndex()}. */
    public void putGlobals(ByteBuffer out) {
        int mode = frameMode;
        if (mode == 0) {
            out.putFloat(0.0F).putFloat(0.0F).putFloat(0.0F).putFloat(0.0F);
            return;
        }
        out.putFloat(frameDirection[0]).putFloat(frameDirection[1]).putFloat(frameDirection[2]).putFloat(mode);
    }

    /** Counts {@link #beginFrame} calls. */
    public int frameId() {
        return frameId;
    }

    /** {@link #writeAnimationDirection} as of this frame; do not modify. */
    public float[] frameDirection() {
        return frameDirection;
    }

    /**
     * A resource pack that replaces {@code terrain.vsh} would read the packed visibility as is, so the vanilla
     * path only runs while the mod's copy of the shader is the one in use.
     */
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

    /**
     * Vanilla path: the section's fade-in visibility with the slide packed into its integer part, in steps of
     * 1/256 block. The mod's {@code terrain.vsh} splits the two again.
     */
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

    /** Forgets every column: a new world. */
    public void resetTracker() {
        events.add(new ColumnEvent(EVENT_RESET, 0L));
    }

    /** F3+A rebuilds every chunk mesh: the loaded columns around the player animate again. */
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
