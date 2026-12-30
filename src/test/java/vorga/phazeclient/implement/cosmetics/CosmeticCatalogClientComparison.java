package vorga.phazeclient.implement.cosmetics;

import com.mojang.blaze3d.systems.RenderSystem;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import com.mojang.blaze3d.pipeline.TextureTarget;
import vorga.phazeclient.api.system.gfx.PhazeGraphics;
import net.minecraft.client.gui.screens.Screen;
import com.mojang.blaze3d.platform.Lighting;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2f;
import vorga.phazeclient.api.system.hud.HudCapture;
import vorga.phazeclient.benchmark.world.WorldRenderFrameSampler;
import vorga.phazeclient.implement.menu.MenuScreen;
import vorga.phazeclient.testsupport.ClientGpu;

import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

final class CosmeticCatalogClientComparison {
    private static final String[] REPRESENTATIVES = {"angel_wings", "gold_crown", "dragon_claw_gauntlets",
            "runic_wrist_rings", "winged_hermes_boots", "aurora_borealis_halo", "frozen_ice_lantern_backpack",
            "tiny_fluffy_cloud_dragon_pet", "kitsune_nine_tails", "iridescent_soap_bubbles_trail",
            "shoulder_owl_pet", "planetary_orrery_aura", "cyberpunk_tech_jacket", "golden_monocle_chain"};
    private static final int WIDTH = 256, HEIGHT = 192;

    static void verify(ClientGameTestContext context) {
        context.runOnClient(client -> {
            for (String id : REPRESENTATIVES) CosmeticsRenderer.requestModelWarmup(id);
        });
        context.waitFor(client -> {
            for (String id : REPRESENTATIVES) if (!CosmeticsRenderer.isCatalogModelReady(id)) return false;
            return true;
        });
        context.runOnClient(client -> verifyImages(client.gameDirectory.toPath()));
        context.runOnClient(client -> {
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
            client.options.pauseOnLostFocus = false;
            client.options.renderDistance().set(3);
            if(!client.gui.hud.isHidden())client.gui.hud.toggle();
            client.player.getAbilities().flying = true;
            client.player.setPos(0, 240, 0);
            client.player.setDeltaMovement(0, 0, 0);
            client.player.setXRot(0);
            client.options.guiScale().set(2);
            client.resizeGui();
            client.gui.setScreen(new CatalogScreen());
        });
        context.getInput().resizeWindow(1280, 720);
        context.waitTicks(100);
        for (int round = 0; round < 3; round++) {
            for (boolean animated : round == 1 ? new boolean[]{true, false} : new boolean[]{false, true}) {
                WorldRenderFrameSampler sample = new WorldRenderFrameSampler(.7, 3, .05, 100_000);
                long[] before = context.computeOnClient(client -> {
                    ((CatalogScreen) client.gui.screen()).animated = animated;
                    CosmeticsPreviewCacheClientTest.sampler = sample;
                    return counters();
                });
                context.waitFor(client -> sample.complete());
                int currentRound = round;
                context.runOnClient(client -> {
                    CosmeticsPreviewCacheClientTest.sampler = null;
                    long[] after = counters();
                    double seconds = sample.actualWarmupSeconds() + sample.actualSampleSeconds()
                            + sample.actualDiagnosticsSeconds();
                    long rasters = after[0] - before[0];
                    double rasterMs = (after[1] - before[1]) / 1e6;
                    var stats = WorldRenderFrameSampler.statistics(sample.rawNanos());
                    require(rasters <= (seconds * 15 + 3) * 6,
                            "Card cache refreshed faster than 15 FPS per visible card: " + rasters);
                    require(!animated || rasters >= seconds * 12 * 6,
                            "Visible animation stalled below 12 FPS: " + rasters);
                    require(animated || rasters <= 6, "Frozen cards repeated their 3D raster");
                    System.out.printf(Locale.ROOT,
                            "CATALOG_STEVE round=%d animated=%s fps=%.1f p95_ms=%.3f rasters=%d elapsed=%.3f raster_ms=%.3f%n",
                            currentRound + 1, animated, stats.fps(), stats.p95Ms(), rasters, seconds, rasterMs);
                });
            }
        }
        context.takeScreenshot("cosmetics-steve-animated-cards");
        context.runOnClient(client -> {
            MenuScreen.INSTANCE.openGui();
            MenuScreen.INSTANCE.openCosmeticsView();
        });
        context.waitTicks(30);
        WorldRenderFrameSampler menuSample = new WorldRenderFrameSampler(.7, 3, .05, 100_000);
        context.runOnClient(client -> CosmeticsPreviewCacheClientTest.sampler = menuSample);
        context.waitFor(client -> menuSample.complete());
        context.runOnClient(client -> {
            CosmeticsPreviewCacheClientTest.sampler = null;
            var stats = WorldRenderFrameSampler.statistics(menuSample.rawNanos());
            System.out.printf(Locale.ROOT, "CATALOG_MENU fps=%.1f p95_ms=%.3f%n", stats.fps(), stats.p95Ms());
        });
        context.takeScreenshot("cosmetics-steve-catalog");
        System.out.println("Cosmetics Steve cards passed: 13 types, accessories, moving pixels, visible-only 15 FPS cache");
    }

    private static void verifyImages(Path runDirectory) {
        BufferedImage sheet = new BufferedImage(WIDTH * 4, (HEIGHT + 22) * 4, BufferedImage.TYPE_INT_ARGB);
        var graphics = sheet.createGraphics();
        graphics.setColor(new java.awt.Color(24, 27, 34));
        graphics.fillRect(0, 0, sheet.getWidth(), sheet.getHeight());
        int index = 0;
        for (String id : REPRESENTATIVES) {
            byte[] first = raster(id, 0), second = raster(id, .8);
            int visible = 0, changed = 0, shirtPixels = 0, pantsPixels = 0;
            long shirtY = 0, pantsY = 0;
            BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
                int p = (y * WIDTH + x) * 4;
                if ((first[p + 3] & 255) > 100) visible++;
                int r = first[p] & 255, g = first[p + 1] & 255, b = first[p + 2] & 255;
                if ((first[p + 3] & 255) > 200 && r < 80 && g > 65 && b > 65 && g > r * 1.5 && b > r * 1.5
                        && Math.abs(g - b) < 35) { shirtPixels++; shirtY += HEIGHT - 1 - y; }
                if ((first[p + 3] & 255) > 200 && r < 95 && g < 90 && b > 55 && b > r * 1.4 && b > g * 1.5) {
                    pantsPixels++; pantsY += HEIGHT - 1 - y;
                }
                if (Math.abs((first[p] & 255) - (second[p] & 255)) > 5
                        || Math.abs((first[p + 1] & 255) - (second[p + 1] & 255)) > 5
                        || Math.abs((first[p + 2] & 255) - (second[p + 2] & 255)) > 5) changed++;
                image.setRGB(x, HEIGHT - 1 - y, (first[p + 3] & 255) << 24 | (first[p] & 255) << 16
                        | (first[p + 1] & 255) << 8 | first[p + 2] & 255);
            }
            require(visible > 200, "Empty Steve/cosmetic card: " + id);
            require(changed > 5, "Animation did not move any rendered pixels: " + id);
            if (id.equals("angel_wings")) {
                require(shirtPixels > 30 && pantsPixels > 30, "Steve's shirt or trousers are missing");
                require(pantsY / (double) pantsPixels > shirtY / (double) shirtPixels + 10,
                        "Steve is upside down in the native thumbnail projection");
            }
            int x = index % 4 * WIDTH, y = index / 4 * (HEIGHT + 22);
            graphics.drawImage(image, x, y, null);
            graphics.setColor(java.awt.Color.WHITE);
            graphics.drawString(id, x + 5, y + HEIGHT + 15);
            System.out.printf("CATALOG_IMAGE id=%s visible=%d moving=%d%n", id, visible, changed);
            index++;
        }
        graphics.dispose();
        try {
            Path output = runDirectory.resolve("screenshots/cosmetics-steve-all-types.png");
            Files.createDirectories(output.getParent());
            javax.imageio.ImageIO.write(sheet, "png", output.toFile());
        } catch (java.io.IOException failure) { throw new AssertionError(failure); }
    }

    static void verifyLighting(Path runDirectory) {
        Path fixture = runDirectory.resolve("catalog-lighting-cube.bbmodel");
        BlockbenchWingModel cosmetic = null;
        try {
            BufferedImage white = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            white.setRGB(0, 0, -1);
            var png = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(white, "png", png);
            String texture = java.util.Base64.getEncoder().encodeToString(png.toByteArray());
            String face = "{\"uv\":[0,0,1,1],\"texture\":0}";
            Files.writeString(fixture, """
                    {"textures":[{"uuid":"white","name":"white.png","width":1,"height":1,
                    "source":"data:image/png;base64,%s"}],"elements":[{"type":"cube","from":[0,0,0],"to":[16,16,16],
                    "faces":{"north":%s,"south":%s,"west":%s,"east":%s,"up":%s,"down":%s}}]}
                    """.formatted(texture, face, face, face, face, face, face));
            cosmetic = BlockbenchWingModel.load(fixture);
            cosmetic.registerTextures("catalog-lighting-comparison");
            var textures = (java.util.List<?>) field(cosmetic, BlockbenchWingModel.class, "textures");
            Object uploaded = textures.getFirst();
            var id = (net.minecraft.resources.Identifier) field(uploaded, uploaded.getClass(), "id");
            var data = new net.minecraft.client.model.geom.builders.MeshDefinition();
            data.getRoot().addOrReplaceChild("cube", net.minecraft.client.model.geom.builders.CubeListBuilder.create().texOffs(0, 0)
                    .addBox(0, -16, 0, 16, 16, 16), net.minecraft.client.model.geom.PartPose.ZERO);
            var vanilla = net.minecraft.client.model.geom.builders.LayerDefinition.create(data, 1, 1).bakeRoot();
            CosmeticLightingFacingChecks.verify(vanilla, cosmetic);
            for (LightingPass pass : LightingPass.values()) compareLighting(runDirectory, vanilla, cosmetic, id, pass);
        } catch (java.io.IOException failure) { throw new AssertionError(failure); }
        finally {
            CosmeticsGpuRenderer.close();
            if (cosmetic != null) cosmetic.close();
            try { Files.deleteIfExists(fixture); }
            catch (java.io.IOException failure) { throw new AssertionError(failure); }
        }
    }

    private enum LightingPass { NATIVE, PAPERDOLL, WORLD_CPU, WORLD_GPU }

    private static void compareLighting(Path runDirectory, net.minecraft.client.model.geom.ModelPart vanilla,
                                        BlockbenchWingModel cosmetic, net.minecraft.resources.Identifier id,
                                        LightingPass pass) throws java.io.IOException {
            String mode = pass.name().toLowerCase(Locale.ROOT).replace('_', '-');
            BufferedImage sheet = new BufferedImage(WIDTH * 4, HEIGHT * 2, BufferedImage.TYPE_INT_ARGB);
            int angleIndex = 0;
            int totalDifferent = 0;
            for (float angle : new float[]{0, 35, 145, 220}) {
                byte[] expected = rasterCube(vanilla, cosmetic, id, angle, false, pass);
                byte[] actual = rasterCube(vanilla, cosmetic, id, angle, true, pass);
                int visible = 0, different = 0, worst = 0;
                for (int y = 0; y < HEIGHT; y++) for (int x = 0; x < WIDTH; x++) {
                    int p = (y * WIDTH + x) * 4;
                    int delta = 0;
                    for (int c = 0; c < 4; c++) delta = Math.max(delta,
                            Math.abs((expected[p + c] & 255) - (actual[p + c] & 255)));
                    if ((expected[p + 3] & 255) > 200) visible++;
                    if (delta > 5) different++;
                    worst = Math.max(worst, delta);
                    for (int row = 0; row < 2; row++) {
                        byte[] pixels = row == 0 ? expected : actual;
                        sheet.setRGB(angleIndex * WIDTH + x, row * HEIGHT + HEIGHT - 1 - y,
                                (pixels[p + 3] & 255) << 24 | (pixels[p] & 255) << 16
                                        | (pixels[p + 1] & 255) << 8 | pixels[p + 2] & 255);
                    }
                }
                System.out.printf("CATALOG_LIGHTING mode=%s angle=%.0f visible=%d different=%d worst=%d%n",
                        mode, angle, visible, different, worst);
                require(visible > 1000, "Native lighting reference is empty");
                totalDifferent += different;
                angleIndex++;
            }
            Path output = runDirectory.resolve("screenshots/cosmetics-" + mode + "-lighting-comparison.png");
            Files.createDirectories(output.getParent());
            javax.imageio.ImageIO.write(sheet, "png", output.toFile());
            require(totalDifferent <= 48, mode + " lighting differs from native model lighting: " + totalDifferent);
    }

    private static byte[] rasterCube(net.minecraft.client.model.geom.ModelPart vanilla, BlockbenchWingModel cosmetic,
                                     net.minecraft.resources.Identifier texture, float yaw, boolean useCosmetic,
                                     LightingPass pass) {
        boolean world = pass == LightingPass.WORLD_CPU || pass == LightingPass.WORLD_GPU;
        boolean gpu = useCosmetic && pass == LightingPass.WORLD_GPU;
        int light = world ? 0xA00070 : 0x00F000F0;
        
        vorga.phazeclient.api.system.gfx.PhazeOffscreen target = ClientGpu.framebuffer("catalog lighting comparison", WIDTH, HEIGHT, true);
        try (var ignored=vorga.phazeclient.api.system.hud.Render2DState.capture(); CosmeticTestRender consumers=new CosmeticTestRender(gpu)) {
            ClientGpu.clear(target, 0);
            CosmeticTestRender.clearDepth(target);
            ClientGpu.useOrtho(world ? ClientGpu.orthoYUp(WIDTH, HEIGHT) : ClientGpu.orthoYDown(WIDTH, HEIGHT), !world);
            RenderSystem.getModelViewStack().identity();
            net.minecraft.client.Minecraft.getInstance().gameRenderer.lighting()
                    .setupFor(world ? Lighting.Entry.LEVEL : Lighting.Entry.ENTITY_IN_UI);
            PoseStack matrices = new PoseStack();
            matrices.translate(WIDTH / 2f, HEIGHT / 2f, 0);
            if (world) matrices.scale(-100, -100, 100);
            else matrices.scale(100, 100, -100);
            matrices.rotate(com.mojang.math.Axis.XP.rotationDegrees(-12));
            matrices.rotate(com.mojang.math.Axis.YP.rotationDegrees(yaw));
            matrices.translate(-.5f, .5f, -.5f);
            if (useCosmetic) {
                matrices.scale(1, -1, 1);
                if (world) {
                    cosmetic.render(matrices, consumers, light, CosmeticsRenderer.STATIC_POSE, matrices.last(), 0);
                } else if (pass == LightingPass.PAPERDOLL) {
                    vorga.phazeclient.implement.hud.PaperDollLightingFixture.draw(() -> cosmetic.render(
                            matrices, consumers, light, CosmeticsRenderer.STATIC_POSE, matrices.last(), 0));
                } else CosmeticsRenderer.renderPreview("none", 1, () -> cosmetic.renderCatalog(
                        matrices, consumers, light, matrices.last()));
            } else vanilla.render(matrices, consumers.getBuffer(net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(texture)),
                    light, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY, -1);
            consumers.draw(target);
            return ClientGpu.readRgba(target);
        } finally {
            if (gpu) {
                CosmeticsGpuRenderer.endFrame();
            }
            target.close();
        }
    }

    private static byte[] raster(String id, double seconds) {
        vorga.phazeclient.api.system.gfx.PhazeOffscreen target = ClientGpu.framebuffer("catalog Steve comparison", WIDTH, HEIGHT, true);
        try (var ignored=vorga.phazeclient.api.system.hud.Render2DState.capture(); CosmeticTestRender consumers=new CosmeticTestRender(false)) {
            ClientGpu.clear(target, 0);
            CosmeticTestRender.clearDepth(target);
            ClientGpu.useOrtho(ClientGpu.orthoYDown(WIDTH, HEIGHT), true);
            RenderSystem.getModelViewStack().identity();
            net.minecraft.client.Minecraft.getInstance().gameRenderer.lighting()
                    .setupFor(Lighting.Entry.ENTITY_IN_UI);
            PoseStack matrices = new PoseStack();
            matrices.translate(WIDTH / 2f, HEIGHT / 2f, 0);
            require(CosmeticsRenderer.renderCatalogMannequin(id, matrices, consumers, WIDTH, HEIGHT, seconds),
                    "Missing warmed catalog fixture: " + id);
            consumers.draw(target);
            return ClientGpu.readRgba(target);
        } finally { target.close(); }
    }

    private static long[] counters() {
        return new long[]{((Number) field(null, CosmeticGuiElementRenderer.class, "rasterCount")).longValue(),
                ((Number) field(null, CosmeticGuiElementRenderer.class, "rasterNanos")).longValue()};
    }

    private static Object field(Object target, Class<?> type, String name) {
        try { Field field = type.getDeclaredField(name); field.setAccessible(true); return field.get(target); }
        catch (ReflectiveOperationException failure) { throw new AssertionError(failure); }
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class CatalogScreen extends Screen {
        boolean animated = true;
        CatalogScreen() { super(Component.literal("Steve catalog cache comparison")); }
        @Override public boolean isPauseScreen() { return false; }
        @Override public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics,int mouseX,int mouseY,float delta){render(PhazeGraphics.of(graphics),mouseX,mouseY,delta);}
        public void render(PhazeGraphics context, int mouseX, int mouseY, float delta) {
            context.fill(0, 0, width, height, 0xFF181B22);
            double seconds = CosmeticsRenderer.previewAnimationSeconds();
            long now = System.nanoTime();
            for (int i = 0; i < 6; i++) {
                int x = width / 2 - 104 + i % 2 * 108, y = 24 + i / 2 * 96;
                String id = REPRESENTATIVES[i];
                long phase = CosmeticCatalogAnimation.frame(id, animated ? seconds : 0);
                context.pictureInPicture((pose,clip)->new CosmeticGuiElementState(id, x, y, x + 100, y + 70, 1,
                        now / CosmeticCatalogAnimation.BUDGET_NANOS, phase, pose, null));
                context.drawString(font, id, x, y + 74, -1, false);
            }
            context.pictureInPicture((pose,clip)->new CosmeticGuiElementState(REPRESENTATIVES[6], 0, 0, 100, 70, 1,
                    now / CosmeticCatalogAnimation.BUDGET_NANOS, CosmeticCatalogAnimation.frame(REPRESENTATIVES[6], seconds),
                    pose, new net.minecraft.client.gui.navigation.ScreenRectangle(-100, -100, 1, 1)));
        }
    }
}
