package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import vorga.phazeclient.api.system.gfx.PhazeTextures;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.resources.Identifier;
import com.mojang.math.Axis;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import vorga.phazeclient.implement.cosmetics.BlockbenchGeometry.Cube;
import vorga.phazeclient.implement.cosmetics.BlockbenchGeometry.Transform;
import static vorga.phazeclient.implement.cosmetics.BlockbenchGeometry.PIXEL;
import static vorga.phazeclient.implement.cosmetics.BlockbenchGeometry.BAKED_QUAD_STRIDE;

final class BlockbenchWingModel {
    private static final Map<String, SharedTexture> SHARED_TEXTURES = new HashMap<>();
    private static final Vector3f NORMAL_VECTOR_SCRATCH = new Vector3f();
    private static final Vector3f POSITION_VECTOR_SCRATCH = new Vector3f();

    private final Map<List<GeometryBatch>, CosmeticsGpuRenderer.Mesh> gpuMeshes = new java.util.IdentityHashMap<>();
    private final List<Texture> textures;
    private final List<List<GeometryBatch>> animatedBatchesByTexture;
    private final List<List<GeometryBatch>> staticBatchesByTexture;
    private final Bounds bounds;
    private Bounds catalogBounds;
    private final Map<String, List<Transform>> markerPaths;
    private final List<Bubble> bubbles;
    private final Texture trailTexture;
    private final List<GeometryBatch> trailBatches;
    private final boolean trail;
    private final Vector3f attachmentPivot;
    private final float unitRadius;
    private final PoseStack.Pose cpuPose = new PoseStack().last();
    private final BlockbenchAnimation animations;
    private final BlockbenchAnimation.Clip walk, tuck;
    private BlockbenchAnimation.Clip motion, posedMotion;
    private BlockbenchAnimation.Clip animation;
    private double animationTime;
    private double motionTime, posedMotionTime;
    private float motionWeight, posedMotionWeight;
    private final Map<Transform, GroupPose> groupPoses = new java.util.IdentityHashMap<>();
    private final Matrix4f gpuPosition = new Matrix4f();
    private final Matrix3f gpuNormal = new Matrix3f();
    private final Map<String, Attachment> attachments;
    private int poseStamp;
    private BlockbenchAnimation.Clip posedAnimation;
    private long posedTime = Long.MIN_VALUE;
    private double localAnimationTime, localMotionTime;
    private CosmeticsPhysics.Pose posedPhysics;
    private final float[] mixedValues = new float[9];
    private final float[] targetValues = new float[9];
    private final SharedPose[] sharedPoses = {new SharedPose(), new SharedPose(), new SharedPose()};
    private long sharedPoseAccess;
    private long sharedPoseBuilds;
    private long sharedPoseHits;

    BlockbenchWingModel(List<Cube> cubes, List<Texture> textures,
                        Map<String, List<Transform>> markerPaths,
                        String attachmentGroup,
                        CosmeticsState.CosmeticType type,
                        BlockbenchAnimation animations) {
        this.animations = animations;
        this.walk = animations.clips().get("walk");
        this.tuck = animations.clips().get("tuck");
        this.animation = animations.select("idle");
        this.markerPaths = Map.copyOf(markerPaths);
        this.trail = type == CosmeticsState.CosmeticType.TRAIL;
        this.bounds = BlockbenchGeometry.calculateBounds(cubes);
        this.attachmentPivot = BlockbenchGeometry.findAttachmentPivot(
                markerPaths, attachmentGroup, type, bounds, cubes
        );
        unitRadius = calculateRadius();
        var layers = BlockbenchGeometry.bake(cubes, textures, animations, type);
        this.animatedBatchesByTexture = layers.animated();
        this.staticBatchesByTexture = layers.fixed();
        List<Texture> registered = new ArrayList<>(textures);
        if (trail) {
            var atlas = BlockbenchGeometry.trailAtlas(textures, staticBatchesByTexture);
            trailTexture = atlas.texture();
            trailBatches = atlas.batches();
            registered.add(trailTexture);
        } else {
            trailTexture = null;
            trailBatches = List.of();
        }
        this.textures = List.copyOf(registered);
        for (Cube cube : cubes) {
            for (Transform transform : cube.parents) groupPoses.computeIfAbsent(transform, GroupPose::new);
        }
        this.attachments = buildAttachments(this.markerPaths, trail ? List.of(trailBatches) : this.staticBatchesByTexture);
        this.bubbles = trail ? markerPaths.entrySet().stream()
                .filter(entry -> entry.getKey().startsWith("bubble_"))
                .map(entry -> new Bubble(entry.getValue().getLast(), attachments.get(entry.getKey()))).toList() : List.of();
        for (Texture texture : textures) {
            texture.binaryGlow = !trail && texture.emissive && texture.opaquePixels != null
                    && !texture.opaquePixels.intersects(texture.translucentPixels);
            texture.opaquePixels = null;
            texture.translucentPixels = null;
        }
    }

    private record Attachment(Vector3f pivot, List<List<GeometryBatch>> layers) {}
    private record Bubble(Transform origin, Attachment attachment) {}

    private static Map<String, Attachment> buildAttachments(Map<String, List<Transform>> paths,
                                                            List<List<GeometryBatch>> layers) {
        Map<String, Attachment> map = new HashMap<>();
        for (var entry : paths.entrySet()) {
            String marker = entry.getKey();
            if (!marker.endsWith("_attachment") && !marker.startsWith("bubble_")) continue;
            List<List<GeometryBatch>> selected = new ArrayList<>(layers.size());
            for (var layer : layers) {
                List<GeometryBatch> parts = new ArrayList<>();
                for (var batch : layer) {
                    for (var parent : batch.parents) if (parent.name().equalsIgnoreCase(marker)) {
                        parts.add(batch);
                        break;
                    }
                }
                selected.add(parts.size() == layer.size() ? layer : List.copyOf(parts));
            }
            map.put(marker, new Attachment(BlockbenchGeometry.groupPivotInModelSpace(entry.getValue()), List.copyOf(selected)));
        }
        return Map.copyOf(map);
    }

    static BlockbenchWingModel load(Path file) throws IOException {
        return load(file, "", CosmeticsState.CosmeticType.WING, "");
    }

    static BlockbenchWingModel load(Path file, String textureVariant) throws IOException {
        return load(file, textureVariant, CosmeticsState.CosmeticType.WING, "");
    }

    static BlockbenchWingModel load(Path file, String textureVariant,
                                    CosmeticsState.CosmeticType type) throws IOException {
        return load(file, textureVariant, type, "");
    }

    static BlockbenchWingModel load(Path file, String textureVariant,
                                    CosmeticsState.CosmeticType type,
                                    String attachmentGroup) throws IOException {
        return BlockbenchGeometry.load(file, textureVariant, type, attachmentGroup);
    }

    Bounds bounds() {
        return bounds;
    }

    Bounds catalogBounds() {
        animate("idle", 0);
        if (catalogBounds != null) return catalogBounds;
        preparePose(CosmeticsRenderer.STATIC_POSE);
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        Vector3f point = new Vector3f();
        for (List<GeometryBatch> batches : staticBatchesByTexture) {
            for (GeometryBatch batch : batches) {
                Matrix4f chain = batch.parents.isEmpty() ? null : groupChain(batch.parents, CosmeticsRenderer.STATIC_POSE);
                for (int offset = 0; offset < batch.vertices.length; offset += BAKED_QUAD_STRIDE) {
                    for (int vertex = 0; vertex < 20; vertex += 5) {
                        int index = offset + vertex;
                        point.set(batch.vertices[index], batch.vertices[index + 1], batch.vertices[index + 2]);
                        if (chain != null) chain.transformPosition(point);
                        minX = Math.min(minX, point.x); minY = Math.min(minY, point.y); minZ = Math.min(minZ, point.z);
                        maxX = Math.max(maxX, point.x); maxY = Math.max(maxY, point.y); maxZ = Math.max(maxZ, point.z);
                    }
                }
            }
        }
        catalogBounds = Float.isFinite(minX) ? new Bounds(minX, minY, minZ, maxX, maxY, maxZ) : bounds;
        return catalogBounds;
    }

    float cullingRadius(float scale) {
        return unitRadius * Math.abs(scale) + 0.5F;
    }

    private float calculateRadius() {
        Bounds attached = attachedBounds(0, 0, 0, 1);
        float x = Math.max(Math.abs(attached.minX()), Math.abs(attached.maxX()));
        float y = Math.max(Math.abs(attached.minY()), Math.abs(attached.maxY()));
        float z = Math.max(Math.abs(attached.minZ()), Math.abs(attached.maxZ()));
        return (float) Math.sqrt(x * x + y * y + z * z);
    }

    Bounds headAttachedBounds() {
        return attachedBounds(-0.5F, 0.0F);
    }

    Bounds attachedBounds(float targetY, float targetZ) {
        return attachedBounds(0, targetY, targetZ, 1);
    }

    Bounds attachedBounds(float targetX, float targetY, float targetZ, float scale) {
        float x = targetX - attachmentPivot.x * PIXEL * scale;
        float y = targetY + attachmentPivot.y * PIXEL * scale;
        float z = targetZ - attachmentPivot.z * PIXEL * scale;
        return new Bounds(x + bounds.minX * scale, y - bounds.maxY * scale, z + bounds.minZ * scale,
                x + bounds.maxX * scale, y - bounds.minY * scale, z + bounds.maxZ * scale);
    }

    float attachmentYForVisualCenter(float targetY) {
        return targetY + bounds.centerY() - attachmentPivot.y * PIXEL;
    }

    void transformToAttachment(PoseStack matrices, float targetX, float targetY,
                               float targetZ, float scale, boolean flipY,
                               float yawDegrees) {
        matrices.translate(targetX, targetY, targetZ);
        if (yawDegrees != 0.0F) {
            matrices.rotate(Axis.YP.rotationDegrees(yawDegrees));
        }
        matrices.scale(scale, flipY ? -scale : scale, scale);
        matrices.translate(-attachmentPivot.x * PIXEL,
                -attachmentPivot.y * PIXEL, -attachmentPivot.z * PIXEL);
    }

    void renderTrailStamp(PoseStack matrices, SubmitNodeCollector consumers, int light, int variant, float fade) {
        List<GeometryBatch> selected = trailBatches;
        if (!bubbles.isEmpty()) {
            Bubble part = bubbles.get(Math.floorMod(variant, bubbles.size()));
            Transform bubble = part.origin;
            matrices.translate((attachmentPivot.x - bubble.ox()) * PIXEL, (attachmentPivot.y - bubble.oy()) * PIXEL,
                    (attachmentPivot.z - bubble.oz()) * PIXEL);
            selected = part.attachment.layers.getFirst();
        }
        if (trailTexture == null || trailTexture.id == null || selected.isEmpty()) return;
        preparePose(CosmeticsRenderer.STATIC_POSE);
        int alpha = (int) (255 * fade) << 24;
        var sample=sampleAnimation();
        var parts=selected;
        boolean paperDoll=vorga.phazeclient.implement.hud.PaperDollRenderer.isDrawing()
                || CosmeticsRenderer.isRenderingPreview();
        SubmitNodeCollector.CustomGeometryRenderer draw = (pose,out)->{
            sample.apply(this);preparePose(CosmeticsRenderer.STATIC_POSE);
            for(var part:parts)renderSingleBatch(part,trailTexture,out,pose,light,CosmeticsRenderer.STATIC_POSE,alpha,paperDoll);
        };
        if (CosmeticsGpuRenderer.eligible(parts.size()) && (!trailTexture.layer.hasBlending()
                || Minecraft.getInstance().gameRenderer.useImprovedTransparency())) {
            var mesh = gpuMeshes.computeIfAbsent(parts, CosmeticsGpuRenderer::acquire);
            draw = new CosmeticsGpuRenderer.Instance(mesh, (pose, buffer) -> {
                sample.apply(this);preparePose(CosmeticsRenderer.STATIC_POSE);
                for (var part : parts) {
                    var chain = groupChain(part.parents, CosmeticsRenderer.STATIC_POSE);
                    var position = pose.pose();var normal = pose.normal();
                    if (chain != null) {
                        position = cpuPose.pose().set(position).mul(chain);
                        normal = cpuPose.normal().set(normal).mul(groupNormal(part.parents, chain));
                    }
                    CosmeticsGpuRenderer.bone(buffer, position, normal,
                            trailTexture.emissive || part.emissive ? 0x00F000F0 : light,
                            trailTexture.emissive || part.emissive ? pulseBrightness(part) / 255F : 1F,
                            (alpha >>> 24) / 255F, false, paperDoll);
                }
            }, draw);
        }
        CosmeticsRenderer.worldCollector(consumers).submitCustomGeometry(matrices, trailTexture.layer, draw);
    }

    void translateAttachmentTo(PoseStack matrices, float targetX, float targetY, float targetZ) {
        matrices.translate(targetX - attachmentPivot.x * PIXEL,
                targetY - attachmentPivot.y * PIXEL,
                targetZ - attachmentPivot.z * PIXEL);
    }

    void render(PoseStack matrices, SubmitNodeCollector consumers, int light,
                CosmeticsPhysics.Pose physics, PoseStack.Pose stableLightingEntry) {
        render(matrices, consumers, light, physics, stableLightingEntry, 0.0F);
    }

    void render(PoseStack matrices, SubmitNodeCollector consumers, int light,
                CosmeticsPhysics.Pose physics, PoseStack.Pose stableLightingEntry, float detailThreshold) {
        boolean flattenHierarchy = physics == CosmeticsRenderer.STATIC_POSE;
        renderInternal(matrices, consumers, light, physics, -1, flattenHierarchy, null, detailThreshold, CosmeticsRenderer.previewAlpha());
    }

    void animate(String clip, double elapsedSeconds) {
        motionWeight = 0;
        if (animations.isEmpty()) return;
        animation = animations.select(clip);
        animationTime = elapsedSeconds;
    }

    void animateMovement(double elapsedSeconds, float amount) {
        animate("idle", elapsedSeconds);
        motionTime = elapsedSeconds;
        motion = walk;
        if (walk != null) motionWeight = Math.clamp(amount, 0.0F, 1.0F);
    }

    void animateJacket(double elapsedSeconds, float amount, float limbFrequency, boolean crouching) {
        animateStride(elapsedSeconds, amount, limbFrequency);
        if (tuck == null || !crouching) return;
        motion = tuck;
        motionTime = tuck.length();
        motionWeight = 1;
    }

    void animateStride(double elapsedSeconds, float amount, float limbFrequency) {
        animateMovement(elapsedSeconds, amount);
        if (motionWeight > 0) motionTime = limbFrequency * .6662F * motion.length() / (2 * Math.PI);
    }

    void renderCatalog(PoseStack matrices, SubmitNodeCollector consumers, int light,
                       PoseStack.Pose stableLightingEntry) {
        renderInternal(matrices, consumers, light, CosmeticsRenderer.STATIC_POSE,
                -1, true);
    }

    void renderLimb(String marker, PoseStack matrices, SubmitNodeCollector consumers, int light,
                    boolean slimArm) {
        Attachment attachment = attachments.get(marker);
        if (attachment == null) return;
        Vector3f pivot = attachment.pivot;
        matrices.pushPose();
        try {
            if (slimArm) matrices.translate(marker.startsWith("right") ? PIXEL * 0.25F : -PIXEL * 0.25F, 0, 0);
            matrices.scale(slimArm ? -0.75F : -1.0F, -1.0F, 1.0F);
            matrices.translate(-pivot.x * PIXEL, -pivot.y * PIXEL, -pivot.z * PIXEL);
            renderAttachment(attachment, matrices, consumers, light);
        } finally {
            matrices.popPose();
        }
    }

    void renderBodyAttachment(String marker, PoseStack matrices, SubmitNodeCollector consumers, int light) {
        Attachment attachment = attachments.get(marker);
        if (attachment == null) return;
        Vector3f pivot = attachment.pivot;
        matrices.pushPose();
        try {
            matrices.scale(1.0F, -1.0F, 1.0F);
            matrices.translate(-pivot.x * PIXEL, -pivot.y * PIXEL, -pivot.z * PIXEL);
            renderAttachment(attachment, matrices, consumers, light);
        } finally {
            matrices.popPose();
        }
    }

    void renderOutline(PoseStack matrices, SubmitNodeCollector consumers,
                       CosmeticsPhysics.Pose physics, int color) {
        AnimationSample sample = sampleAnimation();
        CosmeticsRenderer.worldCollector(consumers).submitCustomGeometry(matrices, RenderTypes.lines(), (pose, lines) -> {
            sample.apply(this);
            drawStack.last().set(pose);
            drawOutline(drawStack, lines, physics, color);
        });
    }

    private void drawOutline(PoseStack matrices, VertexConsumer lines, CosmeticsPhysics.Pose physics, int color) {
        preparePose(physics);
        List<List<GeometryBatch>> batches = physics == CosmeticsRenderer.STATIC_POSE
                ? staticBatchesByTexture : animatedBatchesByTexture;
        for (List<GeometryBatch> textureBatches : batches) {
            for (GeometryBatch batch : textureBatches) {
                Matrix4f chain = batch.parents.isEmpty() ? null : groupChain(batch.parents, physics);
                if (chain != null) {
                    matrices.pushPose();
                    matrices.last().pose().mul(chain);
                    matrices.last().normal().mul(groupNormal(batch.parents, chain));
                }
                try {
                    float[] vertices = batch.vertices;
                    for (int quad = 0; quad < vertices.length; quad += BAKED_QUAD_STRIDE) {
                        for (int edge = 0; edge < 4; edge++) {
                            int from = quad + edge * 5;
                            int to = quad + ((edge + 1) & 3) * 5;
                            float dx = vertices[to] - vertices[from];
                            float dy = vertices[to + 1] - vertices[from + 1];
                            float dz = vertices[to + 2] - vertices[from + 2];
                            float length = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
                            if (length < 0.00001F) continue;
                            PoseStack.Pose position = matrices.last();
                            position.pose().transformDirection(dx, dy, dz, NORMAL_VECTOR_SCRATCH).normalize();
                            float nx = NORMAL_VECTOR_SCRATCH.x;
                            float ny = NORMAL_VECTOR_SCRATCH.y;
                            float nz = NORMAL_VECTOR_SCRATCH.z;
                            lines.addVertex(position, vertices[from], vertices[from + 1], vertices[from + 2])
                                    .setColor(color).setNormal(nx, ny, nz).setLineWidth(1.5F);
                            lines.addVertex(position, vertices[to], vertices[to + 1], vertices[to + 2])
                                    .setColor(color).setNormal(nx, ny, nz).setLineWidth(1.5F);
                        }
                    }
                } finally {
                    if (chain != null) matrices.popPose();
                }
            }
        }
    }

    private void renderInternal(PoseStack matrices, SubmitNodeCollector consumers,
                                 int light, CosmeticsPhysics.Pose physics,
                                 int targetTexture, boolean flattenHierarchy) {
        renderInternal(matrices, consumers, light, physics, targetTexture, flattenHierarchy, null, 0.0F, CosmeticsRenderer.previewAlpha());
    }

    private void renderAttachment(Attachment attachment, PoseStack matrices, SubmitNodeCollector consumers, int light) {
        renderInternal(matrices, consumers, light, CosmeticsRenderer.STATIC_POSE, -1, true, attachment, 0, CosmeticsRenderer.previewAlpha());
    }

    private void renderInternal(PoseStack matrices, SubmitNodeCollector consumers,
                                int light, CosmeticsPhysics.Pose physics,
                                int targetTexture, boolean flattenHierarchy, Attachment attachment, float detailThreshold, float opacity) {
        AnimationSample sample = sampleAnimation();
        // Capture before deferred replay: both native player previews and PaperDoll reflect Y.
        // Native26 PER_FACE_LIGHTING uses winding to select front/back lighting.
        boolean paperDoll = vorga.phazeclient.implement.hud.PaperDollRenderer.isDrawing()
                || CosmeticsRenderer.isRenderingPreview();
        List<List<GeometryBatch>> batchesByTexture = attachment != null ? attachment.layers
                : flattenHierarchy ? staticBatchesByTexture : animatedBatchesByTexture;
        int alpha = (int) (255 * opacity) << 24;
        for (int textureIndex = 0; textureIndex < batchesByTexture.size(); textureIndex++) {
            if (targetTexture >= 0 && targetTexture != textureIndex) continue;
            Texture texture = textures.get(textureIndex);
            if (texture.id == null) continue;
            List<GeometryBatch> batches = batchesByTexture.get(textureIndex);
            if (batches.isEmpty()) continue;
            SubmitNodeCollector.CustomGeometryRenderer draw = (pose, out) -> {
                sample.apply(this);
                preparePose(physics);
                for (int i = 0, n = batches.size(); i < n; i++) {
                    GeometryBatch batch = batches.get(i);
                    if (!batch.hidden(detailThreshold)) renderSingleBatch(batch, texture, out, pose, light, physics, alpha, paperDoll);
                }
            };
            if (consumers instanceof CosmeticsCatalogBatch catalog) {
                catalog.draw(matrices, texture.id, draw);
                continue;
            }
            RenderType layer = opacity == 1.0F && texture.glowCutout != null ? texture.glowCutout : texture.layer;
            if (CosmeticsGpuRenderer.eligible(batches.size()) && (!layer.hasBlending()
                    || Minecraft.getInstance().gameRenderer.useImprovedTransparency())) {
                var mesh = gpuMeshes.computeIfAbsent(batches, CosmeticsGpuRenderer::acquire);
                draw = new CosmeticsGpuRenderer.Instance(mesh, (pose, buffer) -> {
                    sample.apply(this);
                    preparePose(physics);
                    for (var batch : batches) {
                        var chain = groupChain(batch.parents, physics);
                        var p = pose.pose();
                        var n = pose.normal();
                        if (chain != null) {
                            p = cpuPose.pose().set(p).mul(chain);
                            n = cpuPose.normal().set(n).mul(groupNormal(batch.parents, chain));
                        }
                        CosmeticsGpuRenderer.bone(buffer, p, n, texture.emissive || batch.emissive ? 0x00F000F0 : light,
                                texture.emissive || batch.emissive ? pulseBrightness(batch) / 255F : 1F, (alpha >>> 24) / 255F, batch.hidden(detailThreshold), paperDoll);
                    }
                }, draw);
            }
            CosmeticsRenderer.worldCollector(consumers).submitCustomGeometry(matrices, layer, draw);
        }
    }

    private final PoseStack drawStack = new PoseStack();
    private AnimationSample sampleAnimation() {
        return new AnimationSample(animation, animationTime, motion, motionTime, motionWeight);
    }

    private record AnimationSample(BlockbenchAnimation.Clip clip, double time, BlockbenchAnimation.Clip motion,
                                   double motionTime, float weight) {
        void apply(BlockbenchWingModel model) {
            model.animation = clip;
            model.animationTime = time;
            model.motion = motion;
            model.motionTime = motionTime;
            model.motionWeight = weight;
        }
    }

    private void renderSingleBatch(GeometryBatch batch, Texture texture, VertexConsumer out,
                                   PoseStack.Pose position, int light, CosmeticsPhysics.Pose physics, int alpha, boolean paperDoll) {
        float[] vertices = !trail && physics == CosmeticsRenderer.STATIC_POSE && motionWeight == 0
                && !batch.parents.isEmpty() ? sharedGeometry(batch) : null;
        boolean shared = vertices != null;
        if (!shared) vertices = batch.vertices;
        Matrix4f chain = shared || batch.parents.isEmpty() ? null : groupChain(batch.parents, physics);
        if (chain != null) {
            cpuPose.pose().set(position.pose()).mul(chain);
            cpuPose.normal().set(position.normal()).mul(groupNormal(batch.parents, chain));
            position = cpuPose;
        }
        {
            int tint = 0xFFFFFFFF;
            if (texture.emissive || batch.emissive) {
                int brightness = pulseBrightness(batch);
                tint = 0xFF000000 | brightness << 16 | brightness << 8 | brightness;
            }
            tint = alpha | (tint & 0x00FFFFFF);
            emitBatch(vertices, out, position, texture.emissive || batch.emissive ? 0x00F000F0 : light, tint,
                    reverseFaces(position.pose(), paperDoll));
        }
    }

    private int pulseBrightness(GeometryBatch batch) {
        int phase = batch.parents.isEmpty() ? 0 : batch.parents.getLast().name().hashCode();
        double period = animation == null ? 3 : Math.max(.001, animation.length());
        double wave = .5 + .5 * Math.sin((animationTime % period) / period * Math.PI * 2 + (phase & 15) * Math.PI / 8);
        return (int) (175 + 80 * wave);
    }

    static boolean reverseFaces(Matrix4f pose, boolean paperDoll) {
        float determinant = pose.determinant3x3();
        return paperDoll ? determinant > 0 : determinant < 0;
    }

    private static void emitBatch(float[] data, VertexConsumer out,
                                  PoseStack.Pose position, int light, int color, boolean reflected) {
        Matrix4f posMat = position.pose();
        float m00 = posMat.m00(), m01 = posMat.m01(), m02 = posMat.m02();
        float m10 = posMat.m10(), m11 = posMat.m11(), m12 = posMat.m12();
        float m20 = posMat.m20(), m21 = posMat.m21(), m22 = posMat.m22();
        float m30 = posMat.m30(), m31 = posMat.m31(), m32 = posMat.m32();
        var normMat = position.normal();
        float n00 = normMat.m00, n01 = normMat.m01, n02 = normMat.m02;
        float n10 = normMat.m10, n11 = normMat.m11, n12 = normMat.m12;
        float n20 = normMat.m20, n21 = normMat.m21, n22 = normMat.m22;
        for (int offset = 0; offset < data.length; offset += BAKED_QUAD_STRIDE) {
            float dnx = data[offset + 20], dny = data[offset + 21], dnz = data[offset + 22];
            float nx = n00 * dnx + n10 * dny + n20 * dnz;
            float ny = n01 * dnx + n11 * dny + n21 * dnz;
            float nz = n02 * dnx + n12 * dny + n22 * dnz;
            float lenSq = nx * nx + ny * ny + nz * nz;
            if (Math.abs(lenSq - 1.0F) > 1.0E-3F && lenSq > 1.0E-10F) {
                float inv = (float) (1.0 / Math.sqrt(lenSq));
                nx *= inv;
                ny *= inv;
                nz *= inv;
            }
            for (int v = 0; v < 20; v += 5) {
                int o = offset + (reflected ? 15 - v : v);
                float x = data[o], y = data[o + 1], z = data[o + 2];
                out.addVertex(
                        m00 * x + m10 * y + m20 * z + m30,
                        m01 * x + m11 * y + m21 * z + m31,
                        m02 * x + m12 * y + m22 * z + m32,
                        color, data[o + 3], data[o + 4], OverlayTexture.NO_OVERLAY,
                        light, nx, ny, nz);
            }
        }
    }

    private float[] blendedValues(String uuid, BlockbenchAnimation.Bone moving, float[] idle, CosmeticsPhysics.Pose physics) {
        if (moving != null) {
            motion.sampleLocal(moving, localMotionTime, targetValues);
            for (int i = 0; i < idle.length; i++) mixedValues[i] = idle[i] + (targetValues[i] - idle[i]) * motionWeight;
            return mixedValues;
        }
        if ((physics.flap() < .0001F && physics.glide() < .0001F && physics.fold() < .0001F)
                || !"idle".equals(animation.name()) || animations.clips().size() == 1) return idle;
        System.arraycopy(idle, 0, mixedValues, 0, idle.length);
        blendWingClip(uuid, idle, "flap", physics.flap());
        blendWingClip(uuid, idle, "glide", physics.glide());
        blendWingClip(uuid, idle, "fold", physics.fold());
        return mixedValues;
    }

    private void blendWingClip(String uuid, float[] idle, String name, float weight) {
        if (weight < .0001F) return;
        BlockbenchAnimation.Clip clip = animations.clips().get(name);
        if (clip == null || !clip.bones().containsKey(uuid)) return;
        clip.sample(uuid, "fold".equals(name) ? clip.length() * weight : animationTime, targetValues);
        for (int i = 0; i < idle.length; i++) mixedValues[i] += (targetValues[i] - idle[i]) * weight;
    }

    private Matrix4f groupChain(List<Transform> parents, CosmeticsPhysics.Pose physics) {
        if (parents.isEmpty()) return null;
        GroupPose last = groupPoses.get(parents.getLast());
        if (last.stamp == poseStamp) return last.chain;
        Matrix4f previous = null;
        for (int i = 0, n = parents.size(); i < n; i++) {
            Transform transform = parents.get(i);
            GroupPose pose = i == n - 1 ? last : groupPoses.get(transform);
            if (pose.stamp != poseStamp) {
                float flex = transform.depthFlex();
                var bone = animation == null ? null : animation.bones().get(transform.uuid());
                var moving = motionWeight > 0 ? motion.bones().get(transform.uuid()) : null;
                if (animation != null && (bone != null || moving != null)) {
                    if (pose.sampledClip != animation || pose.sampledTime != posedTime) {
                        animation.sampleLocal(bone, localAnimationTime, pose.animationValues);
                        pose.sampledClip = animation;
                        pose.sampledTime = posedTime;
                    }
                    if (previous == null) pose.chain.identity();
                    else pose.chain.set(previous);
                    BlockbenchAnimation.apply(pose.chain, transform.ox(), transform.oy(), transform.oz(),
                            transform.rx(), transform.ry(), transform.rz(), blendedValues(transform.uuid(), moving, pose.animationValues, physics),
                            physics.segmentYaw() * flex * pose.side, physics.segmentPitch() * flex);
                } else {
                    if (previous == null) pose.chain.set(pose.pivotRotation);
                    else pose.chain.set(previous).mul(pose.pivotRotation);
                    if (flex != 0.0F && animations.isEmpty() && !transform.attachment()) {
                        pose.chain.rotateY((float) Math.toRadians(physics.segmentYaw() * flex * pose.side));
                        pose.chain.rotateX((float) Math.toRadians(physics.segmentPitch() * flex));
                    }
                }
                pose.chain.translate(-transform.ox() * PIXEL, -transform.oy() * PIXEL, -transform.oz() * PIXEL);
                pose.stamp = poseStamp;
            }
            previous = pose.chain;
        }
        return previous;
    }

    private Matrix3f groupNormal(List<Transform> parents, Matrix4f chain) {
        GroupPose pose = groupPoses.get(parents.getLast());
        if (pose.normalStamp != poseStamp) {
            chain.normal(pose.normal);
            pose.normalStamp = poseStamp;
        }
        return pose.normal;
    }

    private void preparePose(CosmeticsPhysics.Pose physics) {
        long time = animation == null ? 0L : Double.doubleToLongBits(animationTime);
        if (posedAnimation == animation && posedTime == time && motionWeight == posedMotionWeight
                && (motionWeight == 0 || posedMotion == motion && posedMotionTime == motionTime) && physics.equals(posedPhysics)) return;
        if (animation != null && (posedAnimation != animation || posedTime != time)) {
            localAnimationTime = animation.localTime(animationTime);
        }
        if (motionWeight > 0) localMotionTime = motion.localTime(motionTime);
        posedMotion = motion;
        posedMotionTime = motionTime;
        posedMotionWeight = motionWeight;
        posedAnimation = animation;
        posedTime = time;
        posedPhysics = physics;
        poseStamp++;
    }

    private float[] sharedGeometry(GeometryBatch batch) {
        long time = animation == null ? 0L : Double.doubleToLongBits(animationTime);
        SharedPose selected = null;
        for (SharedPose pose : sharedPoses) {
            if (pose.valid && pose.clip == animation && pose.time == time) { selected = pose; break; }
        }
        if (selected == null) {
            selected = sharedPoses[0];
            for (SharedPose pose : sharedPoses) if (pose.used < selected.used) selected = pose;
            selected.valid = true;
            selected.clip = animation;
            selected.time = time;
            selected.generation++;
        }
        selected.used = ++sharedPoseAccess;
        BakedBatch baked = selected.batches.get(batch);
        if (baked == null) {
            baked = new BakedBatch();
            selected.batches.put(batch, baked);
        }
        if (baked.generation == selected.generation) {
            sharedPoseHits++;
            return baked.vertices;
        }
        if (baked.seenGeneration != selected.generation) {
            baked.seenGeneration = selected.generation;
            return null;
        }
        if (baked.vertices == null) baked.vertices = batch.vertices.clone();
        preparePose(CosmeticsRenderer.STATIC_POSE);
        Matrix4f transform = groupChain(batch.parents, CosmeticsRenderer.STATIC_POSE);
        Matrix3f normal = groupNormal(batch.parents, transform);
        for (int offset = 0; offset < batch.vertices.length; offset += BAKED_QUAD_STRIDE) {
            for (int vertex = 0; vertex < 20; vertex += 5) {
                int index = offset + vertex;
                transform.transformPosition(batch.vertices[index], batch.vertices[index + 1],
                        batch.vertices[index + 2], POSITION_VECTOR_SCRATCH);
                baked.vertices[index] = POSITION_VECTOR_SCRATCH.x;
                baked.vertices[index + 1] = POSITION_VECTOR_SCRATCH.y;
                baked.vertices[index + 2] = POSITION_VECTOR_SCRATCH.z;
            }
            normal.transform(batch.vertices[offset + 20], batch.vertices[offset + 21],
                    batch.vertices[offset + 22], NORMAL_VECTOR_SCRATCH).normalize();
            baked.vertices[offset + 20] = NORMAL_VECTOR_SCRATCH.x;
            baked.vertices[offset + 21] = NORMAL_VECTOR_SCRATCH.y;
            baked.vertices[offset + 22] = NORMAL_VECTOR_SCRATCH.z;
        }
        baked.generation = selected.generation;
        sharedPoseBuilds++;
        return baked.vertices;
    }

    private static final class SharedPose {
        private final Map<GeometryBatch, BakedBatch> batches = new java.util.IdentityHashMap<>();
        private BlockbenchAnimation.Clip clip;
        private long time, used, generation;
        private boolean valid;
    }

    private static final class BakedBatch {
        private float[] vertices;
        private long generation = Long.MIN_VALUE;
        private long seenGeneration = Long.MIN_VALUE;
    }

    private static final class GroupPose {
        private final Matrix4f pivotRotation = new Matrix4f();
        private final Matrix4f chain = new Matrix4f();
        private final Matrix3f normal = new Matrix3f();
        private final float[] animationValues = new float[9];
        private BlockbenchAnimation.Clip sampledClip;
        private long sampledTime = Long.MIN_VALUE;
        private final float side;
        private int stamp = Integer.MIN_VALUE;
        private int normalStamp = Integer.MIN_VALUE;

        private GroupPose(Transform transform) {
            pivotRotation.translation(transform.ox() * PIXEL, transform.oy() * PIXEL, transform.oz() * PIXEL)
                    .rotateZ((float) Math.toRadians(transform.rz()))
                    .rotateY((float) Math.toRadians(transform.ry()))
                    .rotateX((float) Math.toRadians(transform.rx()));
            side = transform.sideSign();
        }
    }

    void registerTextures(String modelKey) throws IOException {
        Minecraft client = Minecraft.getInstance();
        if (client == null) throw new IOException("Minecraft client is not ready");
        for (int index = 0; index < textures.size(); index++) {
            Texture texture = textures.get(index);
            if (texture.image == null) throw new IOException("Texture was already uploaded or released");
            String contentKey = texture.sharedKey;
            SharedTexture shared = SHARED_TEXTURES.get(contentKey);
            if (shared == null) {
                Identifier id = Identifier.fromNamespaceAndPath("phaze", "dynamic/cosmetics/shared/" + contentKey);
                client.getTextureManager().release(id);
                NativeImage image = texture.image;
                var uploaded = PhazeTextures.dynamic("Phaze cosmetic " + modelKey, image);
                texture.image = null;
                try {
                    client.getTextureManager().register(id, uploaded);
                } catch (Throwable error) {
                    uploaded.close();
                    throw error;
                }
                shared = new SharedTexture(id);
                SHARED_TEXTURES.put(contentKey, shared);
            } else {
                texture.image.close();
                texture.image = null;
            }
            shared.references++;
            Identifier id = shared.id;
            texture.id = id;
            if (texture.binaryGlow) texture.glowCutout = RenderTypes.entityCutout(id);
            if (trail) texture.layer = RenderTypes.entityTranslucentEmissive(id);
            else texture.layer = texture.translucent ? RenderTypes.entityTranslucent(id) : RenderTypes.entityCutout(id);
        }
    }

    private static String textureContentKey(NativeImage image) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            int width = image.getWidth(), height = image.getHeight();
            digest.update((byte) (width >>> 24)); digest.update((byte) (width >>> 16));
            digest.update((byte) (width >>> 8)); digest.update((byte) width);
            digest.update((byte) (height >>> 24)); digest.update((byte) (height >>> 16));
            digest.update((byte) (height >>> 8)); digest.update((byte) height);
            for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
                int color = image.getPixel(x, y);
                digest.update((byte) (color >>> 24)); digest.update((byte) (color >>> 16));
                digest.update((byte) (color >>> 8)); digest.update((byte) color);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    void discardDecoded() {
        BlockbenchGeometry.closeDecodedTextures(textures);
    }

    void close() {
        BlockbenchGeometry.closeDecodedTextures(textures);
        Minecraft client = Minecraft.getInstance();
        if (client != null && RenderSystem.isOnRenderThread()) {
            gpuMeshes.values().forEach(CosmeticsGpuRenderer.Mesh::close);
            gpuMeshes.clear();
            for (Texture texture : textures) if (texture.id != null) {
                SharedTexture shared = SHARED_TEXTURES.get(texture.sharedKey);
                if (shared != null && --shared.references == 0) {
                    SHARED_TEXTURES.remove(texture.sharedKey);
                    client.getTextureManager().release(shared.id);
                }
                texture.id = null;
                texture.layer = null;
            }
        }
        for (SharedPose pose : sharedPoses) pose.batches.clear();
    }

    static final class Texture {
        final int fileId;
        final String uuid;
        final int width;
        final int height;
        final boolean emissive;
        final boolean translucent;
        NativeImage image;
        java.util.BitSet opaquePixels;
        java.util.BitSet translucentPixels;
        private Identifier id;
        private RenderType layer;
        private RenderType glowCutout;
        private boolean binaryGlow;
        private final String sharedKey;

        Texture(int fileId, String uuid, int width, int height, NativeImage image, boolean emissive, boolean translucent) {
            this.fileId = fileId;
            this.uuid = uuid;
            this.width = width;
            this.height = height;
            this.image = image;
            this.sharedKey = image == null ? null : textureContentKey(image);
            this.emissive = emissive;
            this.translucent = translucent || emissive;
        }
    }

    private static final class SharedTexture {
        private final Identifier id;
        private int references;
        private SharedTexture(Identifier id) { this.id = id; }
    }

    record GeometryBatch(List<Transform> parents, float detailSize, float[] vertices, boolean emissive) {
        GeometryBatch(List<Transform> parents, float detailSize, float[] vertices) {
            this(parents, detailSize, vertices, false);
        }
        private boolean hidden(float threshold) { return detailSize > 0.0F && detailSize < threshold; }
    }

    record Bounds(float minX, float minY, float minZ,
                  float maxX, float maxY, float maxZ) {
        float width() { return Math.max(0.001F, maxX - minX); }
        float height() { return Math.max(0.001F, maxY - minY); }
        float depth() { return Math.max(0.001F, maxZ - minZ); }
        float centerX() { return (minX + maxX) * 0.5F; }
        float centerY() { return (minY + maxY) * 0.5F; }
        float centerZ() { return (minZ + maxZ) * 0.5F; }
        boolean frontIsXAxis() { return width() < depth(); }
    }

}
