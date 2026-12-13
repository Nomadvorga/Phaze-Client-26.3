package vorga.phazeclient.implement.menu;

import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import vorga.phazeclient.implement.menu.MenuPanoramaRegistry.PanoramaTexture;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.resources.Identifier;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Run only in an isolated game-test directory; this class owns and removes its ZIP fixture. */
public final class PanoramaTextureClientTest implements FabricClientGameTest {
    private static final int[] FACE_TO_PANORAMA = {1, 3, 5, 4, 0, 2};
    private int checks;

    @Override
    public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.runOnClient(this::verifyImmutablePreview);
        Path fixture = context.computeOnClient(client -> createFixture());
        String id = "custom:" + fixture.getFileName().toString().toLowerCase(Locale.ROOT);
        try {
            Snapshot initial = context.computeOnClient(client -> {
                MenuPanoramaRegistry.reload();
                var panorama = MenuPanoramaRegistry.findById(id);
                check(panorama.isCustom(), "fixture is discovered");
                // Reproduce bootstrap discovery without a registered preview. Startup tasks
                // must repair that state even if the descriptor already exists.
                GpuTexture oldPreview = client.getTextureManager().getTexture(panorama.previewTexture()).getTexture();
                client.getTextureManager().release(panorama.previewTexture());
                setField(panorama, "previewTexture", null);
                MenuPanoramaRegistry.startupTextureTasks().forEach(Runnable::run);
                check(oldPreview.isClosed(), "deferred preview replaces a disposed GPU allocation");
                return snapshot(client, id, 0);
            });
            context.runOnClient(client -> {
                MenuPanoramaRegistry.reload();
                verifySame(client, id, initial, "unchanged archive scan");
            });
            for (int cycle = 0; cycle < 2; cycle++) {
                var reload = context.computeOnClient(Minecraft::reloadResourcePacks);
                context.waitFor(client -> reload.isDone() && client.gui.overlay() == null);
                check(!reload.isCompletedExceptionally(), "real pack reload succeeds");
                context.runOnClient(client -> verifySame(client, id, initial, "resource-pack reload"));
            }
            Snapshot changed = context.computeOnClient(client -> {
                rewriteFixture(fixture, 1, false);
                MenuPanoramaRegistry.reload();
                check(initial.previewGpu.isClosed() && initial.cubeGpu.isClosed(),
                        "file changes release the previous preview and cubemap");
                Snapshot replacement = snapshot(client, id, 1);
                check(replacement.descriptor != initial.descriptor, "file changes replace the descriptor");
                return replacement;
            });
            context.runOnClient(client -> {
                rewriteFixture(fixture, 2, true);
                MenuPanoramaRegistry.reload();
                check(changed.previewGpu.isClosed() && changed.cubeGpu.isClosed(),
                        "replacement closes the previous resources before a decode failure");
                var broken = MenuPanoramaRegistry.findById(id);
                broken.getRenderer().prepareTextures(client);
                check(Boolean.TRUE.equals(field(broken, "faceLoadAttempted")), "failed face decode finishes its attempt");
                check(Boolean.FALSE.equals(field(broken, "facesLoaded")) && field(broken, "cubeMapTexture") == null,
                        "partial decode failure retains no cubemap");
                assertNoCpuCopies(broken);
                for (int retry = 0; retry < 3; retry++) {
                    check(!MenuPanoramaRegistry.prepareDynamicCubeMap(client, (Identifier) field(broken, "cubeMapBase")),
                            "unchanged invalid archive is not repeatedly decoded");
                }
                rewriteFixture(fixture, 3, false);
                MenuPanoramaRegistry.reload();
                Snapshot recovered = snapshot(client, id, 3);
                var staleTasks = MenuPanoramaRegistry.startupTextureTasks();
                try {
                    Files.delete(fixture);
                } catch (IOException error) { throw new AssertionError(error); }
                MenuPanoramaRegistry.reload();
                check(recovered.previewGpu.isClosed() && recovered.cubeGpu.isClosed(),
                        "external file deletion closes all GPU resources");
                check(!MenuPanoramaRegistry.findById(id).isCustom(), "external deletion removes the descriptor");
                // A task captured before deletion cannot resurrect that archive's textures.
                staleTasks.forEach(Runnable::run);
                check(field(recovered.descriptor, "cubeMapTexture") == null,
                        "closed descriptor cannot re-upload pixels");
            });
        } finally {
            context.runOnClient(client -> {
                try { Files.deleteIfExists(fixture); }
                catch (IOException error) { throw new AssertionError(error); }
                MenuPanoramaRegistry.reload();
            });
        }
        System.out.println("Panorama texture lifecycle checks passed: " + checks);
    }

    private void verifyImmutablePreview(Minecraft client) {
        Identifier id = Identifier.fromNamespaceAndPath("phaze", "test/panorama-preview");
        NativeImage image = new NativeImage(8, 8, false);
        image.setPixel(0, 0, 0xFF4F9D76);
        PanoramaTexture texture = PanoramaTexture.upload(id, image);
        GpuTexture gpu = texture.getTexture();
        try {
            assertImageClosed(image, "successful preview upload releases native pixels");
            assertNoCpuCopies(texture);
            check(texture.getSampler().getMinFilter() == FilterMode.NEAREST
                            && texture.getSampler().getMagFilter() == FilterMode.NEAREST,
                    "preview keeps nearest filtering");
            check(!gpu.isClosed(), "releasing CPU pixels preserves the uploaded texture");
            check(!texture.getTextureView().isClosed() && gpu.getWidth(0) == 8 && gpu.getHeight(0) == 8,
                    "preview view remains usable after release of native pixels");
        } finally { texture.close(); }
        texture.close();
        check(gpu.isClosed(), "double close safely releases a GPU-only preview");

        NativeImage failed = new NativeImage(8, 8, false);
        try {
            PanoramaTexture.upload(null, failed);
            throw new AssertionError("invalid texture id must fail");
        } catch (NullPointerException expected) {
            assertImageClosed(failed, "constructor failure releases native pixels");
        }

        // Exercise vanilla shutdown independently of the real client's TextureManager.
        TextureManager manager = new TextureManager(client.getResourceManager());
        PanoramaTexture managed = PanoramaTexture.upload(id, new NativeImage(8, 8, false));
        GpuTexture managedGpu = managed.getTexture();
        try {
            manager.register(id, managed);
        } finally { manager.close(); }
        manager.close();
        check(managedGpu.isClosed(), "TextureManager shutdown releases immutable panorama previews");
    }

    private Snapshot snapshot(Minecraft client, String id, int seed) {
        var descriptor = MenuPanoramaRegistry.findById(id);
        descriptor.getRenderer().prepareTextures(client);
        Identifier cubeBase = (Identifier) field(descriptor, "cubeMapBase");
        AbstractTexture cube = client.getTextureManager().getTexture(cubeBase);
        AbstractTexture preview = client.getTextureManager().getTexture(descriptor.previewTexture());
        check(cube instanceof PanoramaTexture && cube == field(descriptor, "cubeMapTexture"),
                "renderer uses the descriptor's native cubemap");
        check(preview instanceof PanoramaTexture && descriptor.hasPreviewTexture(), "preview is uploaded");
        check(Boolean.TRUE.equals(field(descriptor, "facesLoaded")), "all six faces finish uploading");
        check(cube.getSampler().getMinFilter() == FilterMode.LINEAR
                        && cube.getSampler().getMagFilter() == FilterMode.LINEAR,
                "cubemap keeps smooth filtering");
        assertNoCpuCopies(descriptor);
        assertNoCpuCopies(cube);
        assertNoCpuCopies(preview);
        verifyCubePixels(cube.getTexture(), seed);
        return new Snapshot(descriptor, cube, preview, cube.getTexture(), preview.getTexture());
    }

    private void verifySame(Minecraft client, String id, Snapshot previous, String trigger) {
        Snapshot current = snapshot(client, id, 0);
        check(current.descriptor == previous.descriptor && current.cube == previous.cube
                        && current.preview == previous.preview && current.cubeGpu == previous.cubeGpu
                        && current.previewGpu == previous.previewGpu,
                trigger + " preserves existing descriptors, textures and GPU allocations");
        check(!previous.cubeGpu.isClosed() && !previous.previewGpu.isClosed(), trigger + " keeps GPU data live");
        check(Boolean.TRUE.equals(field(current.descriptor.getRenderer(), "cubeMapReady")),
                trigger + " keeps the renderer ready without CPU pixels");
    }

    private void verifyCubePixels(GpuTexture texture, int seed) {
        check(texture.getWidth(0) == 24 && texture.getHeight(0) == 24 && texture.getDepthOrLayers() == 6,
                "native cubemap preserves the common centered face size");
        // RenderPearl has no per-layer readback. Check the exact pixels passed to staging.
        NativeImage[] faces = new NativeImage[6];
        try (NativeImage square = new NativeImage(24, 24, false)) {
            for (int face = 0; face < faces.length; face++) {
                NativeImage image = faces[face] = new NativeImage(32 + face * 2, 24 + face * 2, false);
                for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
                    image.setPixel(x, y, faceColor(face, x, y, seed));
                }
            }
            for (int layer = 0; layer < 6; layer++) {
                PanoramaTexture.copyLayer(faces, layer, square);
                int face = FACE_TO_PANORAMA[layer];
                for (int y : new int[]{0, 12, 23}) for (int x : new int[]{0, 12, 23}) {
                    check(square.getPixel(x, y) == faceColor(face, 4 + face + x, face + 23 - y, seed),
                            "face order, center crop and vertical orientation match the native cubemap");
                }
            }
        } finally {
            for (NativeImage image : faces) if (image != null) image.close();
        }
    }

    private void assertNoCpuCopies(Object owner) {
        for (Field member : owner.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(member.getModifiers())) continue;
            Object value = field(owner, member.getName());
            check(!(value instanceof NativeImage) && !(value instanceof NativeImage[]),
                    owner.getClass().getSimpleName() + " retains no native image copies");
        }
    }

    private void assertImageClosed(NativeImage image, String message) {
        try {
            image.getPixel(0, 0);
            throw new AssertionError(message);
        } catch (IllegalStateException expected) { checks++; }
    }

    private static Path createFixture() {
        MenuPanoramaRegistry.ensureDirectoryExists();
        try {
            Path archive = Files.createTempFile(MenuPanoramaRegistry.getPanoramasDirectory(), "panorama-lifecycle-", ".zip");
            rewriteFixture(archive, 0, false);
            return archive;
        } catch (IOException error) { throw new AssertionError(error); }
    }

    private static void rewriteFixture(Path archive, int seed, boolean corruptFace) {
        try {
            long previousStamp = Files.getLastModifiedTime(archive).toMillis();
            Path png = Files.createTempFile(archive.getParent(), "panorama-lifecycle-face-", ".png");
            try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(archive))) {
                for (int face = 0; face < 6; face++) {
                    output.putNextEntry(new ZipEntry("panorama_" + face + ".png"));
                    if (corruptFace && face == 3) output.write(new byte[]{0, 1, 2, 3});
                    else {
                        try (NativeImage image = new NativeImage(32 + face * 2, 24 + face * 2, false)) {
                            for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
                                image.setPixel(x, y, faceColor(face, x, y, seed));
                            }
                            image.writeToFile(png);
                        }
                        output.write(Files.readAllBytes(png));
                    }
                    output.closeEntry();
                }
            } finally { Files.deleteIfExists(png); }
            Files.setLastModifiedTime(archive, FileTime.fromMillis(Math.max(System.currentTimeMillis(), previousStamp + 2000)));
        } catch (IOException error) { throw new AssertionError(error); }
    }

    private static int faceColor(int face, int x, int y, int seed) {
        return 0xFF000000 | (face * 32 + x) << 16 | (y * 5) << 8 | (seed * 40 + face);
    }

    private static Object field(Object owner, String name) {
        try {
            Field member = owner.getClass().getDeclaredField(name);
            member.setAccessible(true);
            return member.get(owner);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void setField(Object owner, String name, Object value) {
        try {
            Field member = owner.getClass().getDeclaredField(name);
            member.setAccessible(true);
            member.set(owner, value);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }

    private record Snapshot(MenuUiSettings.PanoramaDescriptor descriptor, AbstractTexture cube, AbstractTexture preview,
                            GpuTexture cubeGpu, GpuTexture previewGpu) { }
}
