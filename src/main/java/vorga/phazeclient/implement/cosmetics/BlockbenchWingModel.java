package vorga.phazeclient.implement.cosmetics;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import vorga.phazeclient.api.system.gfx.PhazeTextures;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;

/**
 * Small, deliberately restricted Blockbench reader used for Phaze cosmetics.
 * It accepts the cube + embedded PNG subset emitted by Generic Model projects.
 * No Lua, arbitrary files, or Blockbench scripts are ever executed.
 */
final class BlockbenchWingModel {
    private static final float PIXEL = 1.0F / 16.0F;

    private final List<Cube> cubes;
    private final List<Texture> textures;
    private final Transform root;
    private final Bounds bounds;
    private final Map<String, List<Transform>> markerPaths;
    private final Vector3f attachmentPivot;
    private final PoseStack drawStack = new PoseStack();
    private static final Matrix3f NORMAL_SCRATCH = new Matrix3f();
    private final java.util.IdentityHashMap<Transform, GroupPose> groupPoses = new java.util.IdentityHashMap<>();
    private int poseStamp;
    private int drawStamp;
    private boolean flexCached;
    private int flexYawBits;
    private int flexPitchBits;
    private boolean flexTipsOnly;
    private final long usedTextures;
    private final Matrix4f markerMatrix = new Matrix4f();
    /** The markers some membrane of this model is stretched between; the other named groups are never read. */
    private final MarkerPath[] membraneMarkers;
    private final PoseStack.Pose cubePose = new PoseStack.Pose();
    private final Vector3f uniformNormal = new Vector3f();

    private BlockbenchWingModel(List<Cube> cubes, List<Texture> textures, Transform root,
                                Map<String, List<Transform>> markerPaths) {
        this.cubes = cubes;
        this.textures = textures;
        this.root = root;
        this.bounds = calculateBounds(cubes);
        this.markerPaths = markerPaths;
        this.attachmentPivot = findAttachmentPivot(markerPaths, root);
        long mask = 0L;
        for (Cube cube : cubes) {
            cube.bake(textures);
            mask |= cube.textureMask;
        }
        this.usedTextures = mask;
        this.membraneMarkers = membraneMarkers(cubes, markerPaths);
    }

    private static MarkerPath[] membraneMarkers(List<Cube> cubes, Map<String, List<Transform>> markerPaths) {
        Map<String, MarkerPath> byName = new HashMap<>();
        List<MarkerPath> result = new ArrayList<>();
        for (Cube cube : cubes) {
            String[] names = cube.membrane ? MEMBRANE_MARKERS.get(cube.lowerName) : null;
            if (names == null) continue;
            Vector3f[] corners = new Vector3f[names.length];
            for (int corner = 0; corner < names.length; corner++) {
                String name = names[corner];
                MarkerPath marker = byName.get(name);
                if (marker == null) {
                    List<Transform> path = markerPaths.get(name);
                    if (path == null || path.isEmpty()) continue;
                    Transform[] transforms = path.toArray(new Transform[0]);
                    float[] sides = new float[transforms.length];
                    for (int i = 0; i < transforms.length; i++) sides[i] = transforms[i].sideSign();
                    marker = new MarkerPath(transforms, sides, new Vector3f());
                    byName.put(name, marker);
                    result.add(marker);
                }
                corners[corner] = marker.position;
            }
            cube.membraneCorners = corners;
        }
        return result.toArray(new MarkerPath[0]);
    }

    private record MarkerPath(Transform[] transforms, float[] sides, Vector3f position) { }

    static BlockbenchWingModel load(Path file) throws IOException {
        return load(file, "", CosmeticsState.CosmeticType.WING);
    }

    static BlockbenchWingModel load(Path file, String textureVariant) throws IOException {
        return load(file, textureVariant, CosmeticsState.CosmeticType.WING);
    }

    static BlockbenchWingModel load(
            Path file,
            String textureVariant,
            CosmeticsState.CosmeticType cosmeticType
    ) throws IOException {
        JsonObject root = JsonParser.parseString(readModelJson(file)).getAsJsonObject();
        String modelGroup = "";
        String resolvedTextureVariant = textureVariant == null ? "" : textureVariant;
        if (resolvedTextureVariant.toLowerCase(java.util.Locale.ROOT)
                .startsWith("group:")) {
            modelGroup = resolvedTextureVariant.substring("group:".length()).trim();
            resolvedTextureVariant = "";
        }
        boolean localMeshCoordinates = file.getFileName().toString()
                .toLowerCase(java.util.Locale.ROOT)
                .contains("goldfish");
        Map<String, float[]> spreadPose = switch (cosmeticType) {
            case WING -> readFirstAnimationRotationPose(root, "spread");
            case PET -> readFirstAnimationRotationPose(
                    root, "idle", "BirbIdle", "float"
            );
            default -> Map.of();
        };
        List<Texture> textures = readTextures(
                root.getAsJsonArray("textures"), file, resolvedTextureVariant
        );
        Map<String, Integer> textureIndexByUuid = new HashMap<>();
        for (int i = 0; i < textures.size(); i++) {
            textureIndexByUuid.put(textures.get(i).uuid, i);
            // In .bbmodel face data, numeric references are positions in the
            // texture array. They are not the texture object's optional "id"
            // field (Figura projects commonly contain duplicate and sparse
            // ids). UUID references are supported alongside array indices.
            textureIndexByUuid.put(Integer.toString(i), i);
        }

        List<Cube> cubes = new ArrayList<>();
        Map<String, Cube> cubesByUuid = new HashMap<>();
        JsonArray elements = root.getAsJsonArray("elements");
        if (elements != null) {
            for (JsonElement element : elements) {
                if (!element.isJsonObject()) continue;
                Cube cube = Cube.read(
                        element.getAsJsonObject(),
                        textureIndexByUuid,
                        localMeshCoordinates
                );
                if (cube != null) {
                    cubes.add(cube);
                    cubesByUuid.put(string(element.getAsJsonObject(), "uuid"), cube);
                }
            }
        }
        if (cubes.isEmpty() || textures.isEmpty()) {
            throw new IOException("Blockbench model has no renderable cubes or embedded textures");
        }
        Map<String, Transform> groupDefinitions = readGroupDefinitions(
                root.getAsJsonArray("groups"), spreadPose
        );
        Map<String, List<Transform>> markerPaths = new HashMap<>();
        JsonArray outliner = root.getAsJsonArray("outliner");
        if (outliner != null) {
            for (JsonElement node : outliner) {
                assignParentTransforms(
                        node, List.of(), cubesByUuid, groupDefinitions,
                        spreadPose, markerPaths
                );
            }

            if (cosmeticType == CosmeticsState.CosmeticType.WING) {
                // Figura wing archives are often full avatars. When the
                // project has explicit wing branches, ignore bundled limbs.
                Set<Cube> cosmeticCubes = new HashSet<>();
                for (JsonElement node : outliner) {
                    collectWingCubes(node, false, cubesByUuid, cosmeticCubes);
                }
                if (!cosmeticCubes.isEmpty()) {
                    cubes.removeIf(cube -> !cosmeticCubes.contains(cube));
                }
            } else if (cosmeticType == CosmeticsState.CosmeticType.HAT) {
                String fileName = file.getFileName().toString()
                        .toLowerCase(java.util.Locale.ROOT);
                if (!modelGroup.isBlank()) {
                    // Hat Kid stores six independently toggleable hats in one
                    // Figura avatar. A stable group id turns each one into its
                    // own lightweight catalog entry without executing Lua.
                    Set<Cube> selectedGroup = new HashSet<>();
                    for (JsonElement node : outliner) {
                        collectNamedGroupCubes(
                                node, modelGroup, false,
                                cubesByUuid, selectedGroup
                        );
                    }
                    if (!selectedGroup.isEmpty()) {
                        cubes.removeIf(cube -> !selectedGroup.contains(cube));
                        if (fileName.contains("violet witch")) {
                            // The selected Head branch also contains the
                            // Figura avatar's vanilla head template. Keep all
                            // sibling hat pieces, including the black backing,
                            // but discard those two template cubes.
                            cubes.removeIf(cube ->
                                    "head".equalsIgnoreCase(cube.name)
                                            || "hat".equalsIgnoreCase(cube.name));
                        }
                    }
                } else {
                    // Turtle and the remaining Figura hat projects include a
                    // vanilla player template. Their actual accessory pieces
                    // are the generically named cubes.
                    cubes.removeIf(cube ->
                            !"cube".equalsIgnoreCase(cube.name));
                }
            } else if (cosmeticType == CosmeticsState.CosmeticType.PET) {
                cubes.removeIf(cube -> "collision".equalsIgnoreCase(cube.name));
            }
        }
        Transform rootTransform = cubes.stream()
                .filter(cube -> !cube.parents.isEmpty())
                .map(cube -> cube.parents.getFirst())
                .findFirst()
                .orElse(new Transform("", "", 0.0F, 0.0F, 0.0F,
                        0.0F, 0.0F, 0.0F, 0));
        return new BlockbenchWingModel(
                List.copyOf(cubes), List.copyOf(textures), rootTransform,
                Map.copyOf(markerPaths)
        );
    }

    private static Map<String, Transform> readGroupDefinitions(
            JsonArray groups,
            Map<String, float[]> pose
    ) {
        Map<String, Transform> definitions = new HashMap<>();
        if (groups == null) return definitions;
        for (JsonElement element : groups) {
            if (!element.isJsonObject()) continue;
            JsonObject group = element.getAsJsonObject();
            float[] origin = numbersOrDefault(group.getAsJsonArray("origin"), 3, 0.0F);
            float[] rotation = numbersOrDefault(group.getAsJsonArray("rotation"), 3, 0.0F);
            String uuid = string(group, "uuid");
            if (!uuid.isEmpty()) {
                float[] posed = pose.get(uuid);
                if (posed != null) {
                    rotation[0] += posed[0];
                    rotation[1] += posed[1];
                    rotation[2] += posed[2];
                }
                definitions.put(uuid, new Transform(
                        uuid, string(group, "name"),
                        origin[0], origin[1], origin[2], rotation[0], rotation[1], rotation[2], 0
                ));
            }
        }
        return definitions;
    }

    private static String readModelJson(Path file) throws IOException {
        if (!file.getFileName().toString().toLowerCase().endsWith(".zip")) {
            return Files.readString(file);
        }
        try (ZipFile archive = new ZipFile(file.toFile())) {
            ZipEntry model = archive.stream()
                    .filter(entry -> !entry.isDirectory() && entry.getName().toLowerCase().endsWith(".bbmodel"))
                    .findFirst()
                    .orElseThrow(() -> new IOException("Cosmetic archive contains no .bbmodel file"));
            try (var input = archive.getInputStream(model)) {
                return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            }
        }
    }

    private static void assignParentTransforms(
            JsonElement node,
            List<Transform> parents,
            Map<String, Cube> cubesByUuid,
            Map<String, Transform> groupDefinitions,
            Map<String, float[]> pose,
            Map<String, List<Transform>> markerPaths
    ) {
        if (node.isJsonPrimitive()) {
            Cube cube = cubesByUuid.get(node.getAsString());
            if (cube != null) cube.parents = List.copyOf(parents);
            return;
        }
        if (!node.isJsonObject()) return;
        JsonObject group = node.getAsJsonObject();
        String uuid = string(group, "uuid");
        List<Transform> nestedParents = parents;
        Transform transform = groupDefinitions.get(uuid);
        if (transform == null && group.has("origin")) {
            float[] origin = numbersOrDefault(group.getAsJsonArray("origin"), 3, 0.0F);
            float[] rotation = numbersOrDefault(group.getAsJsonArray("rotation"), 3, 0.0F);
            float[] posed = pose.get(uuid);
            if (posed != null) {
                rotation[0] += posed[0];
                rotation[1] += posed[1];
                rotation[2] += posed[2];
            }
            transform = new Transform(
                    uuid, string(group, "name"),
                    origin[0], origin[1], origin[2], rotation[0], rotation[1], rotation[2], 0
            );
        }
        if (transform != null) {
            transform = transform.atDepth(parents.size());
            nestedParents = new ArrayList<>(parents);
            nestedParents.add(transform);
            if (!transform.name().isBlank()) {
                markerPaths.put(
                        transform.name().toLowerCase(java.util.Locale.ROOT),
                        List.copyOf(nestedParents)
                );
            }
        }
        JsonArray children = group.getAsJsonArray("children");
        if (children != null) {
            for (JsonElement child : children) {
                assignParentTransforms(
                        child, nestedParents, cubesByUuid, groupDefinitions,
                        pose, markerPaths
                );
            }
        }
    }

    /**
     * Figura archives keep their useful rest pose in a Blockbench animation
     * rather than in the outliner rotations. aylDWT calls that pose "spread".
     * Reading the first rotation keyframe gives the authored open-wing shape
     * without executing any Lua bundled in the archive.
     */
    private static Map<String, float[]> readFirstAnimationRotationPose(
            JsonObject root,
            String... animationNames
    ) {
        Map<String, float[]> result = new HashMap<>();
        JsonArray animations = root.getAsJsonArray("animations");
        if (animations == null) return result;
        for (String animationName : animationNames) {
            for (JsonElement element : animations) {
                if (!element.isJsonObject()) continue;
                JsonObject animation = element.getAsJsonObject();
                if (!animationName.equalsIgnoreCase(string(animation, "name"))) continue;
                JsonObject animators = animation.getAsJsonObject("animators");
                if (animators == null) return result;
                for (Map.Entry<String, JsonElement> animatorEntry : animators.entrySet()) {
                    if (!animatorEntry.getValue().isJsonObject()) continue;
                    JsonArray keyframes = animatorEntry.getValue().getAsJsonObject()
                            .getAsJsonArray("keyframes");
                    if (keyframes == null) continue;
                    JsonObject firstRotation = null;
                    float firstTime = Float.POSITIVE_INFINITY;
                    for (JsonElement keyframeElement : keyframes) {
                        if (!keyframeElement.isJsonObject()) continue;
                        JsonObject keyframe = keyframeElement.getAsJsonObject();
                        if (!"rotation".equalsIgnoreCase(string(keyframe, "channel"))) continue;
                        float time = decimal(keyframe, "time", 0.0F);
                        if (time < firstTime) {
                            firstTime = time;
                            firstRotation = keyframe;
                        }
                    }
                    if (firstRotation == null) continue;
                    JsonArray points = firstRotation.getAsJsonArray("data_points");
                    if (points == null || points.isEmpty()
                            || !points.get(0).isJsonObject()) continue;
                    JsonObject point = points.get(0).getAsJsonObject();
                    result.put(animatorEntry.getKey(), new float[]{
                            decimal(point, "x", 0.0F),
                            decimal(point, "y", 0.0F),
                            decimal(point, "z", 0.0F)
                    });
                }
                return result;
            }
        }
        return result;
    }

    private static void collectWingCubes(
            JsonElement node,
            boolean insideWingBranch,
            Map<String, Cube> cubesByUuid,
            Set<Cube> result
    ) {
        if (node.isJsonPrimitive()) {
            if (insideWingBranch) {
                Cube cube = cubesByUuid.get(node.getAsString());
                if (cube != null) result.add(cube);
            }
            return;
        }
        if (!node.isJsonObject()) return;

        JsonObject group = node.getAsJsonObject();
        String name = string(group, "name").toLowerCase(java.util.Locale.ROOT);
        boolean wingBranch = insideWingBranch
                || name.contains("wing")
                || name.contains("membrane")
                || name.contains("elytra");
        JsonArray children = group.getAsJsonArray("children");
        if (children != null) {
            for (JsonElement child : children) {
                collectWingCubes(child, wingBranch, cubesByUuid, result);
            }
        }
    }

    private static void collectNamedGroupCubes(
            JsonElement node,
            String targetGroup,
            boolean insideTarget,
            Map<String, Cube> cubesByUuid,
            Set<Cube> result
    ) {
        if (node.isJsonPrimitive()) {
            if (insideTarget) {
                Cube cube = cubesByUuid.get(node.getAsString());
                if (cube != null) result.add(cube);
            }
            return;
        }
        if (!node.isJsonObject()) return;
        JsonObject group = node.getAsJsonObject();
        boolean selected = insideTarget
                || targetGroup.equalsIgnoreCase(string(group, "name"))
                || targetGroup.equalsIgnoreCase(string(group, "uuid"));
        JsonArray children = group.getAsJsonArray("children");
        if (children == null) return;
        for (JsonElement child : children) {
            collectNamedGroupCubes(
                    child, targetGroup, selected, cubesByUuid, result
            );
        }
    }

    private static List<Texture> readTextures(
            JsonArray source,
            Path modelFile,
            String textureVariant
    ) throws IOException {
        List<Texture> result = new ArrayList<>();
        if (source == null) return result;
        int fallbackId = 0;
        for (JsonElement element : source) {
            if (!element.isJsonObject()) continue;
            JsonObject texture = element.getAsJsonObject();
            String data = string(texture, "source");
            String uuid = string(texture, "uuid");
            String name = string(texture, "name");
            int fileId = integer(texture, "id", fallbackId++);
            int width = integer(texture, "width", 16);
            int height = integer(texture, "height", 16);
            if (!data.startsWith("data:image/png;base64,") || uuid.isEmpty()) continue;
            byte[] png = readArchiveTexture(modelFile, textureVariant, name);
            if (png == null) {
                png = Base64.getDecoder().decode(data.substring(data.indexOf(',') + 1));
            }
            result.add(new Texture(fileId, uuid, width, height, png));
        }
        return result;
    }

    private static byte[] readArchiveTexture(
            Path modelFile,
            String textureVariant,
            String textureName
    ) {
        if (textureName == null || textureName.isBlank()
                || !modelFile.getFileName().toString().toLowerCase().endsWith(".zip")) {
            return null;
        }
        String requested = ((textureVariant == null ? "" : textureVariant)
                + "/" + textureName)
                .replace('\\', '/')
                .replaceAll("/+", "/")
                .replaceFirst("^/", "");
        try (ZipFile archive = new ZipFile(modelFile.toFile())) {
            ZipEntry entry = null;
            if (textureVariant != null && !textureVariant.isBlank()) {
                entry = archive.stream()
                        .filter(candidate -> !candidate.isDirectory()
                                && candidate.getName().equalsIgnoreCase(requested))
                        .findFirst()
                        .orElse(null);
            }
            if (entry == null) {
                String suffix = "/" + textureName;
                entry = archive.stream()
                        .filter(candidate -> !candidate.isDirectory())
                        .filter(candidate -> {
                            String candidateName = candidate.getName().replace('\\', '/');
                            return candidateName.equalsIgnoreCase(textureName)
                                    || candidateName.regionMatches(
                                    true,
                                    Math.max(0, candidateName.length() - suffix.length()),
                                    suffix, 0, suffix.length()
                            );
                        })
                        .findFirst()
                        .orElse(null);
            }
            if (entry == null) return null;
            try (var input = archive.getInputStream(entry)) {
                return input.readAllBytes();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    void render(PoseStack matrices, SubmitNodeCollector collector, int light,
                CosmeticsPhysics.Pose physics, boolean uniformLighting,
                boolean tipsOnlyPhysics, PoseStack.Pose stableLightingEntry) {
        // Drawing is deferred, so the lighting pose is copied now and each texture's geometry is rebuilt
        // from the submitted pose when its batch is drawn.
        PoseStack.Pose lighting = (stableLightingEntry == null ? matrices.last() : stableLightingEntry).copy();
        for (int index = 0; index < textures.size(); index++) {
            Texture texture = textures.get(index);
            if (texture.layer == null || !usesTexture(index)) continue;
            int targetTexture = index;
            collector.submitCustomGeometry(matrices, texture.layer, (pose, buffer) -> {
                drawStack.last().set(pose);
                renderInternal(
                        drawStack, buffer, light, physics, uniformLighting,
                        tipsOnlyPhysics, lighting, targetTexture
                );
            });
        }
    }

    int textureCount() {
        return textures.size();
    }

    /** The registered texture of an index, or null when it is not loaded or nothing uses it. */
    Identifier catalogTexture(int index) {
        Texture texture = textures.get(index);
        return texture.id != null && usesTexture(index) ? texture.id : null;
    }

    /**
     * Writes the authored pose of one texture's geometry for a catalog thumbnail. All vertices get
     * {@code color}: the thumbnails are lit uniformly, which the caller folds into it.
     */
    void emitCatalog(PoseStack matrices, VertexConsumer out, int textureIndex, int color) {
        Cube.faceColor = color;
        try {
            renderInternal(
                    matrices, out, 0x00F000F0, CosmeticsRenderer.STATIC_POSE,
                    true, false, matrices.last(), textureIndex
            );
        } finally {
            Cube.faceColor = 0xFFFFFFFF;
        }
    }

    private boolean usesTexture(int textureIndex) {
        return textureIndex >= 0 && textureIndex < 63 && (usedTextures & 1L << textureIndex) != 0L;
    }

    private void renderInternal(PoseStack matrices, VertexConsumer consumers, int light,
                                CosmeticsPhysics.Pose physics, boolean uniformLighting,
                                boolean tipsOnlyPhysics, PoseStack.Pose stableLightingEntry,
                                int targetTexture) {
        // Keep a shader-compatible normal-space transform from before the
        // mirrored Blockbench groups are applied. Both Wimgs halves can then
        // share one direction without sending raw world-space normals.
        PoseStack.Pose uniformLightingEntry =
                stableLightingEntry == null ? matrices.last() : stableLightingEntry;
        Vector3f faceNormal = uniformLighting
                ? uniformLightingEntry.transformNormal(0.0F, 0.0F, 1.0F, uniformNormal)
                : null;
        // Group matrices and markers only depend on the flex, not on where the model stands: every texture
        // batch of one frame, and every frame of a model that does not flex, reuses them.
        int yawBits = Float.floatToRawIntBits(physics.segmentYaw());
        int pitchBits = Float.floatToRawIntBits(physics.segmentPitch());
        if (!flexCached || yawBits != flexYawBits || pitchBits != flexPitchBits
                || tipsOnlyPhysics != flexTipsOnly) {
            flexCached = true;
            flexYawBits = yawBits;
            flexPitchBits = pitchBits;
            flexTipsOnly = tipsOnlyPhysics;
            poseStamp++;
            updateMarkers(physics, tipsOnlyPhysics);
        }
        drawStamp++;
        try {
            for (int texture = 0; texture < textures.size(); texture++) {
                if (targetTexture >= 0 && texture != targetTexture) continue;
                Cube.faceTexture = texture;
                renderCubes(matrices.last(), consumers, light, physics, tipsOnlyPhysics, faceNormal, texture);
            }
        } finally {
            Cube.faceTexture = -1;
        }
    }

    /** @param faceNormal the one normal every face gets, or null to light each face by its own */
    private void renderCubes(PoseStack.Pose base, VertexConsumer consumers, int light,
                             CosmeticsPhysics.Pose physics, boolean tipsOnlyPhysics,
                             Vector3f faceNormal, int texture) {
        boolean markers = !markerPaths.isEmpty();
        boolean normals = faceNormal == null;
        for (Cube cube : cubes) {
            if (!cube.usesTexture(texture)) continue;
            if (markers && cube.membraneCorners != null) {
                cube.renderMembrane(base, consumers, light, faceNormal);
                continue;
            }
            PoseStack.Pose entry = base;
            GroupPose group = groupChain(cube.parents, physics, tipsOnlyPhysics);
            if (group != null) {
                if (group.posedStamp != drawStamp) {
                    group.posed.set(base);
                    multiplyRigid(group.posed, group.chain, normals);
                    group.posedStamp = drawStamp;
                }
                entry = group.posed;
            }
            if (!cube.localIdentity()) {
                cubePose.set(entry);
                multiplyRigid(cubePose, cube.localTransform(), normals);
                entry = cubePose;
            }
            cube.render(entry, consumers, light, faceNormal);
        }
    }

    /**
     * Group matrices are shared by every cube of the group, so each one is
     * composed once per flex instead of once per cube.
     *
     * @return the innermost group, whose chain is the whole path; null without parents
     */
    private GroupPose groupChain(List<Transform> parents, CosmeticsPhysics.Pose physics, boolean tipsOnlyPhysics) {
        GroupPose previous = null;
        for (int i = 0, n = parents.size(); i < n; i++) {
            Transform transform = parents.get(i);
            GroupPose pose = groupPoses.get(transform);
            if (pose == null) groupPoses.put(transform, pose = new GroupPose(transform));
            if (pose.stamp != poseStamp) {
                if (previous == null) pose.chain.set(pose.pivotRotation);
                else pose.chain.set(previous.chain).mul(pose.pivotRotation);
                float flex = transform.depthFlex(tipsOnlyPhysics);
                if (flex != 0.0F) {
                    pose.chain.rotateY((float) Math.toRadians(physics.segmentYaw() * flex * pose.side));
                    pose.chain.rotateX((float) Math.toRadians(physics.segmentPitch() * flex));
                }
                pose.chain.translate(-transform.ox() * PIXEL, -transform.oy() * PIXEL, -transform.oz() * PIXEL);
                pose.stamp = poseStamp;
            }
            previous = pose;
        }
        return previous;
    }

    /** Rotation/translation only, so the normal matrix is the rotation part. */
    private static void multiplyRigid(PoseStack.Pose entry, Matrix4f transform, boolean normals) {
        entry.pose().mul(transform);
        if (normals) entry.normal().mul(transform.get3x3(NORMAL_SCRATCH));
    }

    private static final class GroupPose {
        /** Pivot translation and authored rotation, before physics flex. */
        final Matrix4f pivotRotation = new Matrix4f();
        final Matrix4f chain = new Matrix4f();
        /** The submitted pose times the chain, for the batch being drawn. */
        final PoseStack.Pose posed = new PoseStack.Pose();
        final float side;
        int stamp = Integer.MIN_VALUE;
        int posedStamp = Integer.MIN_VALUE;

        GroupPose(Transform transform) {
            pivotRotation.translation(transform.ox() * PIXEL, transform.oy() * PIXEL, transform.oz() * PIXEL)
                    .rotateZ((float) Math.toRadians(transform.rz()))
                    .rotateY((float) Math.toRadians(transform.ry()))
                    .rotateX((float) Math.toRadians(transform.rx()));
            side = transform.sideSign();
        }
    }

    private void updateMarkers(CosmeticsPhysics.Pose physics, boolean tipsOnlyPhysics) {
        Matrix4f matrix = markerMatrix;
        for (MarkerPath path : membraneMarkers) {
            Transform[] transforms = path.transforms;
            matrix.identity();
            for (int i = 0; i < transforms.length; i++) {
                transforms[i].apply(matrix, physics, tipsOnlyPhysics, path.sides[i]);
            }
            Transform marker = transforms[transforms.length - 1];
            matrix.transformPosition(path.position.set(marker.ox * PIXEL, marker.oy * PIXEL, marker.oz * PIXEL));
        }
    }

    private static final Map<String, String[]> MEMBRANE_MARKERS = Map.ofEntries(
            Map.entry("rightmembrane1", new String[]{"rightmbodyup", "rightmwing", "rightmwing", "rightmbodyup"}),
            Map.entry("rightmembrane2", new String[]{"rightmwing", "rightmbodyup", "rightmback", "rightmwing"}),
            Map.entry("rightmembrane3", new String[]{"rightmbodyup", "rightmfront", "rightmback", "rightmbodyup"}),
            Map.entry("rightmembrane4", new String[]{"rightmwing", "rightmback", "rightmrib3", "rightmfinger3"}),
            Map.entry("rightmembrane5", new String[]{"rightmback", "rightmfront", "rightmrib3", "rightmrib3"}),
            Map.entry("rightmembrane6", new String[]{"rightmfinger3", "rightmrib3", "rightmrib2", "rightmfinger2"}),
            Map.entry("rightmembrane7", new String[]{"rightmrib3", "rightmfront", "rightmmetacarpus", "rightmrib2"}),
            Map.entry("rightmembrane8", new String[]{"rightmfinger2", "rightmrib2", "rightmrib1", "rightmfinger1"}),
            Map.entry("rightmembrane9", new String[]{"rightmrib2", "rightmmetacarpus", "rightmmetacarpus", "rightmrib1"}),
            Map.entry("leftmembrane1", new String[]{"leftmbodyup", "leftmwing", "leftmwing", "leftmbodyup"}),
            Map.entry("leftmembrane2", new String[]{"leftmwing", "leftmbodyup", "leftmback", "leftmwing"}),
            Map.entry("leftmembrane3", new String[]{"leftmbodyup", "leftmfront", "leftmback", "leftmbodyup"}),
            Map.entry("leftmembrane4", new String[]{"leftmwing", "leftmback", "leftmrib3", "leftmfinger3"}),
            Map.entry("leftmembrane5", new String[]{"leftmback", "leftmfront", "leftmrib3", "leftmrib3"}),
            Map.entry("leftmembrane6", new String[]{"leftmfinger3", "leftmrib3", "leftmrib2", "leftmfinger2"}),
            Map.entry("leftmembrane7", new String[]{"leftmrib3", "leftmfront", "leftmmetacarpus", "leftmrib2"}),
            Map.entry("leftmembrane8", new String[]{"leftmfinger2", "leftmrib2", "leftmrib1", "leftmfinger1"}),
            Map.entry("leftmembrane9", new String[]{"leftmrib2", "leftmmetacarpus", "leftmmetacarpus", "leftmrib1"})
    );

    Bounds bounds() {
        return bounds;
    }

    /**
     * Computes the authored, static model bounds after every Blockbench group
     * and cube transform has been applied. Card previews use this instead of
     * guessing a player-relative offset/scale.
     */
    private static Bounds calculateBounds(List<Cube> cubes) {
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float minZ = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        float maxZ = Float.NEGATIVE_INFINITY;

        for (Cube cube : cubes) {
            Matrix4f transform = new Matrix4f();
            for (Transform parent : cube.parents) {
                parent.applyStatic(transform);
            }
            transform.translate(cube.ox * PIXEL, cube.oy * PIXEL, cube.oz * PIXEL);
            transform.rotateZ((float) Math.toRadians(cube.rz));
            transform.rotateY((float) Math.toRadians(cube.ry));
            transform.rotateX((float) Math.toRadians(cube.rx));
            if (!cube.localMeshCoordinates) {
                transform.translate(
                        -cube.ox * PIXEL,
                        -cube.oy * PIXEL,
                        -cube.oz * PIXEL
                );
            }

            for (float x : new float[]{cube.x1, cube.x2}) {
                for (float y : new float[]{cube.y1, cube.y2}) {
                    for (float z : new float[]{cube.z1, cube.z2}) {
                        Vector3f point = transform.transformPosition(
                                new Vector3f(x * PIXEL, y * PIXEL, z * PIXEL)
                        );
                        minX = Math.min(minX, point.x);
                        minY = Math.min(minY, point.y);
                        minZ = Math.min(minZ, point.z);
                        maxX = Math.max(maxX, point.x);
                        maxY = Math.max(maxY, point.y);
                        maxZ = Math.max(maxZ, point.z);
                    }
                }
            }
        }

        if (!Float.isFinite(minX)) {
            return new Bounds(-0.5F, -0.5F, -0.5F, 0.5F, 0.5F, 0.5F);
        }
        return new Bounds(minX, minY, minZ, maxX, maxY, maxZ);
    }

    void scaleAroundRoot(PoseStack matrices, float scale) {
        if (scale == 1.0F) return;
        translateToRoot(matrices);
        matrices.scale(scale, scale, scale);
        translateFromRoot(matrices);
    }

    void translateAttachmentTo(
            PoseStack matrices,
            float targetX,
            float targetY,
            float targetZ
    ) {
        matrices.translate(
                targetX - attachmentPivot.x * PIXEL,
                targetY - attachmentPivot.y * PIXEL,
                targetZ - attachmentPivot.z * PIXEL
        );
    }

    void transformCenterTo(
            PoseStack matrices,
            float targetX,
            float targetY,
            float targetZ,
            float scale,
            float yawDegrees
    ) {
        matrices.translate(targetX, targetY, targetZ);
        matrices.scale(scale, scale, scale);
        if (yawDegrees != 0.0F) {
            matrices.rotate(Axis.YP.rotationDegrees(yawDegrees));
        }
        matrices.translate(-bounds.centerX(), -bounds.centerY(), -bounds.centerZ());
    }

    /**
     * Figura WORLD companions are authored with Y pointing up, while the
     * vanilla player-model matrix used by the feature renderer points down.
     * Keep the companion at one stable shoulder-side anchor and correct that
     * axis here instead of making every imported pet carry a special case.
     */
    void transformCompanionTo(
            PoseStack matrices,
            float targetX,
            float targetY,
            float targetZ,
            float scale,
            float yawDegrees
    ) {
        matrices.translate(targetX, targetY, targetZ);
        matrices.scale(scale, -scale, scale);
        if (yawDegrees != 0.0F) {
            matrices.rotate(Axis.YP.rotationDegrees(yawDegrees));
        }
        matrices.translate(-bounds.centerX(), -bounds.centerY(), -bounds.centerZ());
    }

    /**
     * Keeps an authored Blockbench attachment group (for example {@code Head})
     * at the vanilla model-part origin. Unlike bounds-centering this preserves
     * the artist's intended offset of a hat or companion relative to the head.
     */
    void transformGroupPivotTo(
            PoseStack matrices,
            String groupName,
            float targetX,
            float targetY,
            float targetZ,
            float scale,
            float yawDegrees,
            boolean flipY
    ) {
        Transform pivot = groupName == null
                ? null
                : lastTransform(markerPaths.get(
                groupName.toLowerCase(java.util.Locale.ROOT)
        ));
        if (pivot == null) {
            transformCenterTo(
                    matrices, targetX, targetY, targetZ, scale, yawDegrees
            );
            return;
        }
        matrices.translate(targetX, targetY, targetZ);
        matrices.scale(scale, flipY ? -scale : scale, scale);
        if (yawDegrees != 0.0F) {
            matrices.rotate(Axis.YP.rotationDegrees(yawDegrees));
        }
        matrices.translate(
                -pivot.ox * PIXEL,
                -pivot.oy * PIXEL,
                -pivot.oz * PIXEL
        );
    }

    /**
     * Centers an imported companion above vanilla's 8px head and places the
     * lowest rendered point exactly on the head's top plane (local y=-0.5).
     * Figura avatars may keep their cosmetic mesh far away from the Head
     * pivot, so bounds are the only stable attachment reference here.
     */
    void transformOntoHead(
            PoseStack matrices,
            float scale,
            float yawDegrees
    ) {
        matrices.scale(scale, -scale, scale);
        if (yawDegrees != 0.0F) {
            matrices.rotate(Axis.YP.rotationDegrees(yawDegrees));
        }
        matrices.translate(
                -bounds.centerX(),
                0.5F / scale - bounds.minY(),
                -bounds.centerZ()
        );
    }

    void rotateAroundRootX(PoseStack matrices, float degrees) {
        if (degrees == 0.0F) return;
        translateToRoot(matrices);
        matrices.rotate(Axis.XP.rotationDegrees(degrees));
        translateFromRoot(matrices);
    }

    void rotateAroundBoundsX(PoseStack matrices, float degrees) {
        if (degrees == 0.0F) return;
        matrices.translate(
                bounds.centerX(), bounds.centerY(), bounds.centerZ()
        );
        matrices.rotate(Axis.XP.rotationDegrees(degrees));
        matrices.translate(
                -bounds.centerX(), -bounds.centerY(), -bounds.centerZ()
        );
    }

    void rotateAroundRootY(PoseStack matrices, float degrees) {
        if (degrees == 0.0F) return;
        translateToRoot(matrices);
        matrices.rotate(Axis.YP.rotationDegrees(degrees));
        translateFromRoot(matrices);
    }

    void rotateAroundRootZ(PoseStack matrices, float degrees) {
        if (degrees == 0.0F) return;
        translateToRoot(matrices);
        matrices.rotate(Axis.ZP.rotationDegrees(degrees));
        translateFromRoot(matrices);
    }

    void rotateAroundGroupZ(PoseStack matrices, String groupName, float degrees) {
        if (degrees == 0.0F || groupName == null) return;
        List<Transform> path = markerPaths.get(groupName.toLowerCase(java.util.Locale.ROOT));
        if (path == null || path.isEmpty()) {
            rotateAroundRootZ(matrices, degrees);
            return;
        }
        Transform pivot = path.getLast();
        matrices.translate(pivot.ox * PIXEL, pivot.oy * PIXEL, pivot.oz * PIXEL);
        matrices.rotate(Axis.ZP.rotationDegrees(degrees));
        matrices.translate(-pivot.ox * PIXEL, -pivot.oy * PIXEL, -pivot.oz * PIXEL);
    }

    private void translateToRoot(PoseStack matrices) {
        matrices.translate(
                attachmentPivot.x * PIXEL,
                attachmentPivot.y * PIXEL,
                attachmentPivot.z * PIXEL
        );
    }

    private void translateFromRoot(PoseStack matrices) {
        matrices.translate(
                -attachmentPivot.x * PIXEL,
                -attachmentPivot.y * PIXEL,
                -attachmentPivot.z * PIXEL
        );
    }

    private static Vector3f findAttachmentPivot(
            Map<String, List<Transform>> markerPaths,
            Transform fallback
    ) {
        Transform left = lastTransform(markerPaths.get("leftwing"));
        Transform right = lastTransform(markerPaths.get("rightwing"));
        if (left != null && right != null) {
            return new Vector3f(
                    (left.ox + right.ox) * 0.5F,
                    (left.oy + right.oy) * 0.5F,
                    (left.oz + right.oz) * 0.5F
            );
        }
        for (String preferred : new String[]{"wings_root", "wings", "body"}) {
            Transform transform = lastTransform(markerPaths.get(preferred));
            if (transform != null) {
                return new Vector3f(transform.ox, transform.oy, transform.oz);
            }
        }
        return new Vector3f(fallback.ox, fallback.oy, fallback.oz);
    }

    private static Transform lastTransform(List<Transform> path) {
        return path == null || path.isEmpty() ? null : path.getLast();
    }

    void registerTextures(String modelKey) throws IOException {
        Minecraft client = Minecraft.getInstance();
        if (client == null) throw new IOException("Minecraft client is not ready");
        for (int i = 0; i < textures.size(); i++) {
            Texture texture = textures.get(i);
            Identifier id = Identifier.fromNamespaceAndPath("phaze", "dynamic/cosmetics/" + modelKey + "/" + i);
            NativeImage image = NativeImage.read(new ByteArrayInputStream(texture.png));
            client.getTextureManager().release(id);
            client.getTextureManager().register(id, PhazeTextures.dynamic("Phaze cosmetic " + modelKey, image));
            texture.id = id;
            texture.layer = RenderTypes.entityTranslucent(id);
        }
    }

    private static final class Texture {
        private final int fileId;
        private final String uuid;
        private final int width;
        private final int height;
        private final byte[] png;
        private Identifier id;
        private RenderType layer;

        private Texture(int fileId, String uuid, int width, int height, byte[] png) {
            this.fileId = fileId;
            this.uuid = uuid;
            this.width = width;
            this.height = height;
            this.png = png;
        }
    }

    private static final class Cube {
        /** Texture index whose faces are emitted in the current pass; render thread only. */
        static int faceTexture = -1;
        static int faceColor = 0xFFFFFFFF;
        private static final Vector3f SCRATCH_POSITION = new Vector3f();
        private static final Vector3f SCRATCH_NORMAL = new Vector3f();
        private static final Vector3f SCRATCH_EDGE = new Vector3f();
        private static final Vector3f SCRATCH_MEMBRANE = new Vector3f();

        private final String name;
        private final float x1, y1, z1, x2, y2, z2, ox, oy, oz, rx, ry, rz;
        private final float px1, py1, pz1, px2, py2, pz2;
        private final Map<String, Face> faces;
        private final Face north, south, west, east, up, down;
        private final long textureMask;
        private final List<MeshFace> meshFaces;
        private final boolean localMeshCoordinates;
        private final String lowerName;
        private final boolean membrane;
        private Matrix4f localTransform;
        private boolean localIdentity;
        private List<Transform> parents = List.of();
        /** The four markers a membrane is stretched between (null where the model lacks one), else null. */
        private Vector3f[] membraneCorners;

        private Cube(String name,
                     float x1, float y1, float z1, float x2, float y2, float z2,
                     float ox, float oy, float oz, float rx, float ry, float rz,
                     Map<String, Face> faces, List<MeshFace> meshFaces,
                     boolean localMeshCoordinates) {
            this.name = name;
            this.lowerName = name.toLowerCase(java.util.Locale.ROOT);
            this.membrane = lowerName.contains("membrane");
            this.x1 = x1; this.y1 = y1; this.z1 = z1;
            this.x2 = x2; this.y2 = y2; this.z2 = z2;
            this.px1 = x1 * PIXEL; this.py1 = y1 * PIXEL; this.pz1 = z1 * PIXEL;
            this.px2 = x2 * PIXEL; this.py2 = y2 * PIXEL; this.pz2 = z2 * PIXEL;
            this.ox = ox; this.oy = oy; this.oz = oz;
            this.rx = rx; this.ry = ry; this.rz = rz;
            this.faces = faces;
            this.north = faces.get("north");
            this.south = faces.get("south");
            this.west = faces.get("west");
            this.east = faces.get("east");
            this.up = faces.get("up");
            this.down = faces.get("down");
            this.textureMask = textureMask(faces, meshFaces);
            this.meshFaces = meshFaces;
            this.localMeshCoordinates = localMeshCoordinates;
        }

        static Cube read(
                JsonObject object,
                Map<String, Integer> textureIndices,
                boolean localMeshCoordinates
        ) {
            String type = string(object, "type");
            if ("mesh".equals(type) || "beveled_cuboid".equals(type)) {
                return readMesh(
                        object, textureIndices, true
                );
            }
            if (!"cube".equals(type)) return null;
            float[] from = numbers(object.getAsJsonArray("from"), 3);
            float[] to = numbers(object.getAsJsonArray("to"), 3);
            // Blockbench omits zero-valued rotation (and occasionally origin)
            // arrays. Treat those missing properties as zero rather than
            // discarding the cube. This is required by both simplewings and
            // most of the aylDWT geometry.
            float[] origin = numbersOrDefault(object.getAsJsonArray("origin"), 3, 0.0F);
            float[] rotation = numbersOrDefault(object.getAsJsonArray("rotation"), 3, 0.0F);
            if (from == null || to == null) return null;
            Map<String, Face> faces = new HashMap<>();
            JsonObject rawFaces = object.getAsJsonObject("faces");
            if (rawFaces != null) {
                for (Map.Entry<String, JsonElement> entry : rawFaces.entrySet()) {
                    if (!entry.getValue().isJsonObject()) continue;
                    JsonObject raw = entry.getValue().getAsJsonObject();
                    float[] uv = numbers(raw.getAsJsonArray("uv"), 4);
                    Integer texture = textureIndices.get(string(raw, "texture"));
                    if (uv != null && texture != null) faces.put(entry.getKey(), new Face(uv, texture));
                }
            }
            return faces.isEmpty() ? null : new Cube(
                    string(object, "name"),
                    from[0], from[1], from[2], to[0], to[1], to[2],
                    origin[0], origin[1], origin[2], rotation[0], rotation[1], rotation[2],
                    faces, List.of(), false);
        }

        private static Cube readMesh(
                JsonObject object,
                Map<String, Integer> textureIndices,
                boolean localMeshCoordinates
        ) {
            JsonObject rawVertices = object.getAsJsonObject("vertices");
            JsonObject rawFaces = object.getAsJsonObject("faces");
            if (rawVertices == null || rawFaces == null) return null;

            Map<String, float[]> positions = new HashMap<>();
            float minX = Float.POSITIVE_INFINITY;
            float minY = Float.POSITIVE_INFINITY;
            float minZ = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY;
            float maxY = Float.NEGATIVE_INFINITY;
            float maxZ = Float.NEGATIVE_INFINITY;
            for (Map.Entry<String, JsonElement> entry : rawVertices.entrySet()) {
                if (!entry.getValue().isJsonArray()) continue;
                float[] point = numbers(entry.getValue().getAsJsonArray(), 3);
                if (point == null) continue;
                positions.put(entry.getKey(), point);
                minX = Math.min(minX, point[0]);
                minY = Math.min(minY, point[1]);
                minZ = Math.min(minZ, point[2]);
                maxX = Math.max(maxX, point[0]);
                maxY = Math.max(maxY, point[1]);
                maxZ = Math.max(maxZ, point[2]);
            }

            List<MeshFace> faces = new ArrayList<>();
            for (Map.Entry<String, JsonElement> entry : rawFaces.entrySet()) {
                if (!entry.getValue().isJsonObject()) continue;
                JsonObject face = entry.getValue().getAsJsonObject();
                Integer texture = textureIndices.get(string(face, "texture"));
                JsonArray faceVertices = face.getAsJsonArray("vertices");
                JsonObject rawUv = face.getAsJsonObject("uv");
                if (texture == null || faceVertices == null || rawUv == null
                        || faceVertices.size() < 3) {
                    continue;
                }
                List<MeshVertex> vertices = new ArrayList<>(faceVertices.size());
                for (JsonElement vertexElement : faceVertices) {
                    String vertexId = vertexElement.getAsString();
                    float[] point = positions.get(vertexId);
                    JsonElement uvElement = rawUv.get(vertexId);
                    float[] uv = uvElement != null && uvElement.isJsonArray()
                            ? numbers(uvElement.getAsJsonArray(), 2)
                            : null;
                    if (point != null && uv != null) {
                        vertices.add(new MeshVertex(
                                point[0], point[1], point[2], uv[0], uv[1]
                        ));
                    }
                }
                if (vertices.size() >= 3) {
                    faces.add(new MeshFace(
                            texture,
                            List.copyOf(orderMeshFace(vertices))
                    ));
                }
            }
            if (faces.isEmpty() || !Float.isFinite(minX)) return null;
            float[] origin = numbersOrDefault(object.getAsJsonArray("origin"), 3, 0.0F);
            float[] rotation = numbersOrDefault(object.getAsJsonArray("rotation"), 3, 0.0F);
            return new Cube(
                    string(object, "name"),
                    minX, minY, minZ, maxX, maxY, maxZ,
                    origin[0], origin[1], origin[2],
                    rotation[0], rotation[1], rotation[2],
                    Map.of(), List.copyOf(faces),
                    localMeshCoordinates
            );
        }

        /**
         * Blockbench/Figura exporters do not agree on quad vertex order. Some
         * archives use perimeter order, others store a 2x2 grid, and the
         * Goldfish avatar mixes rotations that make a two-candidate heuristic
         * ambiguous. Sort the vertices geometrically around the face centroid;
         * UV coordinates remain attached to their vertex, so this produces a
         * valid perimeter for every planar mesh without model-specific hacks.
         */
        private static List<MeshVertex> orderMeshFace(List<MeshVertex> vertices) {
            if (vertices.size() != 4) return vertices;
            Vector3f center = new Vector3f();
            for (MeshVertex vertex : vertices) {
                center.add(vertex.x, vertex.y, vertex.z);
            }
            center.mul(0.25F);

            Vector3f referenceNormal = null;
            outer:
            for (int a = 0; a < vertices.size() - 2; a++) {
                for (int b = a + 1; b < vertices.size() - 1; b++) {
                    for (int c = b + 1; c < vertices.size(); c++) {
                        MeshVertex va = vertices.get(a);
                        MeshVertex vb = vertices.get(b);
                        MeshVertex vc = vertices.get(c);
                        Vector3f candidate = new Vector3f(
                                vb.x - va.x, vb.y - va.y, vb.z - va.z
                        ).cross(new Vector3f(
                                vc.x - va.x, vc.y - va.y, vc.z - va.z
                        ));
                        if (candidate.lengthSquared() > 1.0E-8F) {
                            referenceNormal = candidate.normalize();
                            break outer;
                        }
                    }
                }
            }
            if (referenceNormal == null) return vertices;

            MeshVertex first = vertices.getFirst();
            Vector3f axisU = new Vector3f(
                    first.x - center.x, first.y - center.y, first.z - center.z
            );
            if (axisU.lengthSquared() < 1.0E-8F) return vertices;
            axisU.normalize();
            Vector3f axisV = new Vector3f(referenceNormal).cross(axisU).normalize();

            List<MeshVertex> ordered = new ArrayList<>(vertices);
            ordered.sort((left, right) -> {
                float leftAngle = faceAngle(left, center, axisU, axisV);
                float rightAngle = faceAngle(right, center, axisU, axisV);
                return Float.compare(leftAngle, rightAngle);
            });

            MeshVertex a = ordered.get(0);
            MeshVertex b = ordered.get(1);
            MeshVertex c = ordered.get(2);
            Vector3f sortedNormal = new Vector3f(
                    b.x - a.x, b.y - a.y, b.z - a.z
            ).cross(new Vector3f(
                    c.x - a.x, c.y - a.y, c.z - a.z
            ));
            if (sortedNormal.dot(referenceNormal) < 0.0F) {
                java.util.Collections.reverse(ordered);
            }
            return ordered;
        }

        private static float faceAngle(
                MeshVertex vertex,
                Vector3f center,
                Vector3f axisU,
                Vector3f axisV
        ) {
            Vector3f offset = new Vector3f(
                    vertex.x - center.x,
                    vertex.y - center.y,
                    vertex.z - center.z
            );
            return (float) Math.atan2(offset.dot(axisV), offset.dot(axisU));
        }

        private static boolean skipTexture(int textureIndex) {
            return faceTexture >= 0 && textureIndex != faceTexture;
        }

        boolean isMembrane() {
            return membrane;
        }

        /** Blockbench rotates cubes in XYZ order around their origin. */
        Matrix4f localTransform() {
            return localTransform;
        }

        /** True when the local transform leaves every pose as it is. */
        boolean localIdentity() {
            return localIdentity;
        }

        void bake(List<Texture> textures) {
            Matrix4f transform = new Matrix4f()
                    .translation(ox * PIXEL, oy * PIXEL, oz * PIXEL)
                    .rotateZ((float) Math.toRadians(rz))
                    .rotateY((float) Math.toRadians(ry))
                    .rotateX((float) Math.toRadians(rx));
            if (!localMeshCoordinates) transform.translate(-ox * PIXEL, -oy * PIXEL, -oz * PIXEL);
            localTransform = transform;
            localIdentity = transform.m00() == 1.0F && transform.m01() == 0.0F && transform.m02() == 0.0F
                    && transform.m03() == 0.0F
                    && transform.m10() == 0.0F && transform.m11() == 1.0F && transform.m12() == 0.0F
                    && transform.m13() == 0.0F
                    && transform.m20() == 0.0F && transform.m21() == 0.0F && transform.m22() == 1.0F
                    && transform.m23() == 0.0F
                    && transform.m30() == 0.0F && transform.m31() == 0.0F && transform.m32() == 0.0F
                    && transform.m33() == 1.0F;
            for (Face face : faces.values()) face.bake(textures);
            for (MeshFace face : meshFaces) face.bake(textures);
        }

        boolean usesTexture(int textureIndex) {
            return textureIndex >= 0 && textureIndex < 63 && (textureMask & 1L << textureIndex) != 0L;
        }

        private static long textureMask(Map<String, Face> faces, List<MeshFace> meshFaces) {
            long mask = 0L;
            for (Face face : faces.values()) mask |= textureBit(face.textureIndex);
            for (MeshFace face : meshFaces) mask |= textureBit(face.textureIndex);
            return mask;
        }

        private static long textureBit(int textureIndex) {
            return textureIndex >= 0 && textureIndex < 63 ? 1L << textureIndex : 0L;
        }

        void renderMembrane(PoseStack.Pose base, VertexConsumer consumers, int light, Vector3f faceNormal) {
            Vector3f a = membraneCorners[0];
            Vector3f b = membraneCorners[1];
            Vector3f c = membraneCorners[2];
            Vector3f d = membraneCorners[3];
            if (a == null || b == null || c == null || d == null) return;
            Vector3f normal = SCRATCH_MEMBRANE.set(b).sub(a)
                    .cross(SCRATCH_EDGE.set(d).sub(a));
            if (normal.lengthSquared() < 1.0E-8F) {
                normal.set(0.0F, 0.0F, 1.0F);
            } else {
                normal.normalize();
            }
            drawMembraneFace(north, base, consumers, light, faceNormal, a, b, c, d,
                    normal.x, normal.y, normal.z);
            drawMembraneFace(south, base, consumers, light, faceNormal, d, c, b, a,
                    -normal.x, -normal.y, -normal.z);
        }

        private void drawMembraneFace(Face face, PoseStack.Pose base, VertexConsumer consumers, int light,
                                      Vector3f faceNormal,
                                      Vector3f a, Vector3f b, Vector3f c, Vector3f d,
                                      float nx, float ny, float nz) {
            if (face == null || face.texture == null || skipTexture(face.textureIndex)) return;
            if (face.texture.id == null) return;
            Matrix4f matrix = base.pose();
            Vector3f normal = faceNormal != null ? faceNormal : base.transformNormal(nx, ny, nz, SCRATCH_NORMAL);
            vertex(consumers, matrix, a.x, a.y, a.z, face.u0, face.v1, light, normal);
            vertex(consumers, matrix, b.x, b.y, b.z, face.u1, face.v1, light, normal);
            vertex(consumers, matrix, c.x, c.y, c.z, face.u1, face.v0, light, normal);
            vertex(consumers, matrix, d.x, d.y, d.z, face.u0, face.v0, light, normal);
        }

        void render(PoseStack.Pose entry, VertexConsumer consumers, int light, Vector3f faceNormal) {
            if (!meshFaces.isEmpty()) {
                renderMesh(entry, consumers, light, faceNormal);
                return;
            }
            drawFace(north, entry, consumers, light, faceNormal, px2, py1, pz1, px1, py1, pz1, px1, py2, pz1, px2, py2, pz1, 0, 0, -1);
            drawFace(south, entry, consumers, light, faceNormal, px1, py1, pz2, px2, py1, pz2, px2, py2, pz2, px1, py2, pz2, 0, 0, 1);
            drawFace(west, entry, consumers, light, faceNormal, px1, py1, pz1, px1, py1, pz2, px1, py2, pz2, px1, py2, pz1, -1, 0, 0);
            drawFace(east, entry, consumers, light, faceNormal, px2, py1, pz2, px2, py1, pz1, px2, py2, pz1, px2, py2, pz2, 1, 0, 0);
            drawFace(up, entry, consumers, light, faceNormal, px1, py2, pz1, px1, py2, pz2, px2, py2, pz2, px2, py2, pz1, 0, 1, 0);
            drawFace(down, entry, consumers, light, faceNormal, px1, py1, pz2, px1, py1, pz1, px2, py1, pz1, px2, py1, pz2, 0, -1, 0);
        }

        private void renderMesh(PoseStack.Pose entry, VertexConsumer consumers, int light, Vector3f faceNormal) {
            Matrix4f matrix = entry.pose();
            for (MeshFace face : meshFaces) {
                float[] baked = face.baked;
                if (baked == null || skipTexture(face.textureIndex) || face.texture.id == null) continue;
                Vector3f normal = faceNormal != null ? faceNormal
                        : entry.transformNormal(face.normal.x, face.normal.y, face.normal.z, SCRATCH_NORMAL);
                for (int i = 0; i < 20; i += 5) {
                    vertex(consumers, matrix, baked[i], baked[i + 1], baked[i + 2], baked[i + 3], baked[i + 4],
                            light, normal);
                }
            }
        }

        /** Corners are in blocks already. */
        private void drawFace(Face face, PoseStack.Pose entry, VertexConsumer consumers, int light,
                              Vector3f faceNormal,
                              float ax, float ay, float az, float bx, float by, float bz,
                              float cx, float cy, float cz, float dx, float dy, float dz,
                              float nx, float ny, float nz) {
            if (face == null || face.texture == null || skipTexture(face.textureIndex)) return;
            if (face.texture.id == null) return;
            Matrix4f matrix = entry.pose();
            // With uniform lighting every face gets one entity-space direction: Wimgs has mirrored group
            // transforms, and this keeps both halves equally lit.
            Vector3f normal = faceNormal != null ? faceNormal : entry.transformNormal(nx, ny, nz, SCRATCH_NORMAL);
            vertex(consumers, matrix, ax, ay, az, face.u0, face.v1, light, normal);
            vertex(consumers, matrix, bx, by, bz, face.u1, face.v1, light, normal);
            vertex(consumers, matrix, cx, cy, cz, face.u1, face.v0, light, normal);
            vertex(consumers, matrix, dx, dy, dz, face.u0, face.v0, light, normal);
        }

        /** A whole vertex at once: the buffer writes those without looking up each element. */
        private static void vertex(VertexConsumer out, Matrix4f matrix, float x, float y, float z,
                                   float u, float v, int light, Vector3f normal) {
            Vector3f position = matrix.transformPosition(x, y, z, SCRATCH_POSITION);
            out.addVertex(position.x, position.y, position.z, faceColor, u, v, OverlayTexture.NO_OVERLAY, light,
                    normal.x, normal.y, normal.z);
        }
    }

    private static final class Face {
        private final float[] uv;
        private final int textureIndex;
        /** Null when the face refers to no texture of the model. */
        private Texture texture;
        private float u0, v0, u1, v1;

        private Face(float[] uv, int textureIndex) {
            this.uv = uv;
            this.textureIndex = textureIndex;
        }

        void bake(List<Texture> textures) {
            if (textureIndex < 0 || textureIndex >= textures.size()) return;
            texture = textures.get(textureIndex);
            u0 = uv[0] / texture.width;
            v0 = uv[1] / texture.height;
            u1 = uv[2] / texture.width;
            v1 = uv[3] / texture.height;
        }
    }

    private record MeshVertex(float x, float y, float z, float u, float v) { }

    private static final class MeshFace {
        private final int textureIndex;
        private final List<MeshVertex> vertices;
        private final Vector3f normal;
        private Texture texture;
        /** Four vertices of x, y, z in blocks and u, v in 0..1; null when the face cannot be drawn. */
        private float[] baked;

        MeshFace(int textureIndex, List<MeshVertex> vertices) {
            this.textureIndex = textureIndex;
            this.vertices = vertices;
            this.normal = faceNormal(vertices);
        }

        void bake(List<Texture> textures) {
            if (textureIndex < 0 || textureIndex >= textures.size() || vertices.size() < 3) return;
            texture = textures.get(textureIndex);
            float[] out = new float[20];
            for (int corner = 0; corner < 4; corner++) {
                // A triangle repeats its last vertex.
                MeshVertex vertex = vertices.get(corner < 3 || vertices.size() >= 4 ? corner : 2);
                int i = corner * 5;
                out[i] = vertex.x * PIXEL;
                out[i + 1] = vertex.y * PIXEL;
                out[i + 2] = vertex.z * PIXEL;
                out[i + 3] = vertex.u / texture.width;
                out[i + 4] = vertex.v / texture.height;
            }
            baked = out;
        }

        private static Vector3f faceNormal(List<MeshVertex> vertices) {
            if (vertices.size() < 3) return new Vector3f(0.0F, 0.0F, 1.0F);
            MeshVertex a = vertices.get(0), b = vertices.get(1), c = vertices.get(2);
            Vector3f normal = new Vector3f(b.x - a.x, b.y - a.y, b.z - a.z)
                    .cross(new Vector3f(c.x - a.x, c.y - a.y, c.z - a.z));
            return normal.lengthSquared() < 1.0E-8F ? normal.set(0.0F, 0.0F, 1.0F) : normal.normalize();
        }
    }

    /** A Blockbench group pivot. Applied root-to-leaf before its cube. */
    private record Transform(
            String uuid,
            String name,
            float ox, float oy, float oz,
            float rx, float ry, float rz,
            int depth
    ) {
        Transform atDepth(int depth) {
            return new Transform(uuid, name, ox, oy, oz, rx, ry, rz, depth);
        }

        void apply(PoseStack matrices, CosmeticsPhysics.Pose physics,
                   boolean tipsOnlyPhysics) {
            matrices.translate(ox * PIXEL, oy * PIXEL, oz * PIXEL);
            matrices.rotate(Axis.ZP.rotationDegrees(rz));
            matrices.rotate(Axis.YP.rotationDegrees(ry));
            matrices.rotate(Axis.XP.rotationDegrees(rx));
            float flex = depthFlex(tipsOnlyPhysics);
            if (flex != 0.0F) {
                matrices.rotate(Axis.YP.rotationDegrees(
                        physics.segmentYaw() * flex * sideSign()
                ));
                matrices.rotate(Axis.XP.rotationDegrees(physics.segmentPitch() * flex));
            }
            matrices.translate(-ox * PIXEL, -oy * PIXEL, -oz * PIXEL);
        }

        void apply(Matrix4f matrix, CosmeticsPhysics.Pose physics,
                   boolean tipsOnlyPhysics, float side) {
            matrix.translate(ox * PIXEL, oy * PIXEL, oz * PIXEL);
            matrix.rotateZ((float) Math.toRadians(rz));
            matrix.rotateY((float) Math.toRadians(ry));
            matrix.rotateX((float) Math.toRadians(rx));
            float flex = depthFlex(tipsOnlyPhysics);
            if (flex != 0.0F) {
                matrix.rotateY((float) Math.toRadians(
                        physics.segmentYaw() * flex * side
                ));
                matrix.rotateX((float) Math.toRadians(physics.segmentPitch() * flex));
            }
            matrix.translate(-ox * PIXEL, -oy * PIXEL, -oz * PIXEL);
        }

        void applyStatic(Matrix4f matrix) {
            matrix.translate(ox * PIXEL, oy * PIXEL, oz * PIXEL);
            matrix.rotateZ((float) Math.toRadians(rz));
            matrix.rotateY((float) Math.toRadians(ry));
            matrix.rotateX((float) Math.toRadians(rx));
            matrix.translate(-ox * PIXEL, -oy * PIXEL, -oz * PIXEL);
        }

        private float depthFlex(boolean tipsOnlyPhysics) {
            if (tipsOnlyPhysics) {
                if (depth < 4) return 0.0F;
                return depth == 4 ? 0.65F : 1.15F;
            }
            return switch (depth) {
                case 0 -> 0.0F;
                case 1 -> 0.08F;
                case 2 -> 0.24F;
                case 3 -> 0.48F;
                case 4 -> 0.74F;
                default -> 1.0F;
            };
        }

        private float sideSign() {
            String normalized = name.toLowerCase(java.util.Locale.ROOT);
            if (normalized.contains("left")) return -1.0F;
            return 1.0F;
        }
    }

    record Bounds(float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
        float width() {
            return Math.max(0.001F, maxX - minX);
        }

        float height() {
            return Math.max(0.001F, maxY - minY);
        }

        float depth() {
            return Math.max(0.001F, maxZ - minZ);
        }

        float centerX() {
            return (minX + maxX) * 0.5F;
        }

        float centerY() {
            return (minY + maxY) * 0.5F;
        }

        float centerZ() {
            return (minZ + maxZ) * 0.5F;
        }

        boolean frontIsXAxis() {
            return width() < depth();
        }
    }

    private static String string(JsonObject object, String key) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsString() : "";
    }

    private static int integer(JsonObject object, String key, int fallback) {
        return object.has(key) && object.get(key).isJsonPrimitive() ? object.get(key).getAsInt() : fallback;
    }

    private static float decimal(JsonObject object, String key, float fallback) {
        if (!object.has(key) || !object.get(key).isJsonPrimitive()) return fallback;
        try {
            return Float.parseFloat(object.get(key).getAsString());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static float[] numbers(JsonArray array, int expectedSize) {
        if (array == null || array.size() != expectedSize) return null;
        float[] values = new float[expectedSize];
        for (int i = 0; i < expectedSize; i++) {
            values[i] = array.get(i).getAsFloat();
        }
        return values;
    }

    private static float[] numbersOrDefault(JsonArray array, int expectedSize, float fallback) {
        float[] values = numbers(array, expectedSize);
        if (values != null) return values;
        values = new float[expectedSize];
        java.util.Arrays.fill(values, fallback);
        return values;
    }
}
