package vorga.phazeclient.implement.cosmetics;

import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.rendertype.RenderType;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.Difficulty;
import vorga.phazeclient.api.feature.module.setting.implement.BooleanSetting;
import vorga.phazeclient.implement.features.modules.client.Theme;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

public final class CosmeticsLocalRegressionClientTest implements FabricClientGameTest {
    private static final boolean BASELINE = Boolean.getBoolean("phaze.cosmetics.baseline");
    private static final boolean SMALL_GROUP = Boolean.getBoolean("phaze.cosmetics.smallGroup");
    private static final int WARMUP_FRAMES = Integer.getInteger("phaze.cosmetics.warmupFrames", 32);
    private static final int MEASURE_FRAMES = Integer.getInteger("phaze.cosmetics.measureFrames", 128);
    private static final com.sun.management.ThreadMXBean ALLOCATIONS =
            (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
    private int checks;
    private final List<RemotePlayer> players = new ArrayList<>();
    private double normalProjection, normalLodDistance;
    private long parityInstances, parityDraws;

    @Override public void runTest(ClientGameTestContext context) {
        context.waitFor(client -> client.gui.overlay() == null);
        context.getInput().resizeWindow(1280, 720);
        context.runOnClient(client -> {
            require(client.gameDirectory.toPath().toAbsolutePath().getParent().getFileName().toString().equals("build"), "isolated game dir");
            client.options.enableVsync().set(false);
            client.options.framerateLimit().set(260);
            client.options.pauseOnLostFocus = false;
            client.options.renderDistance().set(2);
            client.options.fov().set(70);
            if(!client.gui.hud.isHidden())client.gui.hud.toggle();
            if (!BASELINE && !net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("sodium")) checkBulkVertices();
        });
        try (var world = context.worldBuilder().adjustSettings(creator -> {
            creator.setName("Phaze cosmetics crowd verification");
            creator.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
            creator.setDifficulty(Difficulty.PEACEFUL);
        }).create()) {
            world.getConnection().waitForChunksRender();
            context.runOnClient(client -> {
                client.gui.setScreen(null);
                client.options.setCameraType(CameraType.FIRST_PERSON);
                client.player.setNoGravity(true);
                client.player.getAbilities().flying = true;
                if (!SMALL_GROUP) client.player.setPos(0,200,0);
                client.player.setDeltaMovement(0, 0, 0);
                client.player.setYRot(0); client.player.setXRot(0);
                Theme.getInstance().hideAllOtherCosmetics.setValue(false);
            });
            context.waitTicks(400);
            if (SMALL_GROUP) context.runOnClient(this::compareGpuPixels);
            if (!BASELINE && !SMALL_GROUP) context.runOnClient(client -> {
                checkDistanceRendering(client);
                compareGpuPixels(client);
                checkGpuIndexRanges();
                parityInstances = ((Number) field(CosmeticsGpuRenderer.class, "instances")).longValue();
                parityDraws = ((Number) field(CosmeticsGpuRenderer.class, "draws")).longValue();
            });
            StringBuilder report = new StringBuilder("1280x720, 70 degree FOV, same world/camera; frame time includes glFinish; "
                    + WARMUP_FRAMES + " warmup + " + MEASURE_FRAMES + " measured frames per sample.\n");
            for (int count : SMALL_GROUP ? new int[]{1, 3, 5} : new int[]{20, 50, 100}) {
                context.runOnClient(client -> spawn(client, count));
                context.waitTicks(40);
                if (SMALL_GROUP) context.runOnClient(client -> players.forEach(owner ->
                        require(CosmeticsSyncService.getInstance().wingSelectionFor(owner.getUUID()) != null, "remote outfit loaded")));
                double[] off = new double[5], on = new double[5];
                for (int round = 0; round < off.length; round++) {
                    boolean first = round % 2 == 0;
                    double a = context.computeOnClient(client -> measure(client, first));
                    double b = context.computeOnClient(client -> measure(client, !first));
                    on[round] = first ? a : b;
                    off[round] = first ? b : a;
                }
                String line = String.format(Locale.ROOT, "%d players: no cosmetics %.3f ms (%.0f FPS), cosmetics %.3f ms (%.0f FPS)%n",
                        count, median(off), 1000 / median(off), median(on), 1000 / median(on));
                report.append(line); System.out.print("COSMETICS_CROWD " + line);
                context.runOnClient(client -> {
                    Theme.getInstance().hideAllOtherCosmetics.setValue(false);
                    CosmeticTestRender.renderFrame(client);
                    require(!CosmeticsRenderer.renderCostSnapshot().isEmpty(), "actual cosmetic emission observed");
                    if (SMALL_GROUP) {
                        require(CosmeticsRenderer.renderCostSnapshot().size() >= count * 5, "distinct outfits rendered");
                        require(com.mojang.blaze3d.systems.RenderSystem.getDevice().getLastDebugMessages().isEmpty(), "small group draws without GL errors");
                    } else checkPoseSharing();
                });
                context.waitTicks(3);
                System.out.println("Crowd screenshot: " + context.takeScreenshot("cosmetics-crowd-" + count));
            }
            if (SMALL_GROUP) {
                System.out.println("Small group checks passed: " + checks);
                return;
            }
            if (!BASELINE) context.runOnClient(client -> {
                normalProjection = ((Number) field(CosmeticsRenderer.class, "frameProjectionScale")).doubleValue();
                normalLodDistance = ((Number) field(((Map<?, ?>) field(CosmeticsRenderer.class, "PLAYER_CONTEXTS")).get(100_004), "distanceSq")).doubleValue();
            });
            context.runOnClient(client -> client.options.fov().set(30));
            context.waitTicks(10);
            if (!BASELINE) context.runOnClient(client -> {
                require(CosmeticsRenderer.effectiveAnimationTime(64, .123456) == .123456, "near animation remains continuous");
                Object contexts = field(CosmeticsRenderer.class, "PLAYER_CONTEXTS");
                int near = 0;
                for (Object entry : ((Map<?, ?>) contexts).values()) {
                    double distance = ((Number) field(entry, "distanceSq")).doubleValue();
                    if (distance < 256) near++;
                }
                require(near > 0, "zoom restores near LOD in actual world-render contexts");
                double projection = ((Number) field(CosmeticsRenderer.class, "frameProjectionScale")).doubleValue();
                double distance = ((Number) field(((Map<?, ?>) contexts).get(100_004), "distanceSq")).doubleValue();
                require(projection > normalProjection * 2 && distance < normalLodDistance / 4
                                && Math.abs(distance / normalLodDistance * Math.pow(projection / normalProjection, 2) - 1) < .03,
                        "the same rendered player's LOD follows the magnified world projection: " + normalProjection + " -> " + projection
                                + ", distanceSq " + normalLodDistance + " -> " + distance);
                checkPoseSharing();
            });
            System.out.println("Crowd zoom screenshot: " + context.takeScreenshot("cosmetics-crowd-100-zoom"));
            context.runOnClient(client -> client.options.fov().set(70));
            context.waitTicks(10);
            if (!BASELINE && net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("logical_zoom")) {
                context.runOnClient(client -> logicalZoomKey().setDown(true));
                try {
                    context.waitTicks(10);
                    context.runOnClient(client -> {
                        double projection = ((Number) field(CosmeticsRenderer.class, "frameProjectionScale")).doubleValue();
                        double distance = ((Number) field(((Map<?, ?>) field(CosmeticsRenderer.class, "PLAYER_CONTEXTS")).get(100_004), "distanceSq")).doubleValue();
                        require(projection > normalProjection * 4 && distance < normalLodDistance / 16,
                                "actual Logical Zoom restores detailed LOD for the same player");
                        System.out.println("Logical Zoom projection " + normalProjection + " -> " + projection
                                + ", same-player LOD distanceSq " + normalLodDistance + " -> " + distance);
                    });
                    System.out.println("Crowd mod zoom screenshot: " + context.takeScreenshot("cosmetics-crowd-logical-zoom"));
                } finally {
                    context.runOnClient(client -> logicalZoomKey().setDown(false));
                }
                context.waitTicks(10);
            }
            if (!BASELINE) {
                context.runOnClient(client -> {
                    client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.SPYGLASS));
                    client.options.keyUse.setDown(true);
                });
                context.waitTicks(20);
                context.runOnClient(client -> {
                    require(client.player.isUsingItem() && client.player.getUseItem().is(net.minecraft.world.item.Items.SPYGLASS), "vanilla spyglass is active");
                    double projection = ((Number) field(CosmeticsRenderer.class, "frameProjectionScale")).doubleValue();
                    require(projection > normalProjection * 5, "spyglass magnification reaches the same LOD projection");
                });
                System.out.println("Crowd spyglass screenshot: " + context.takeScreenshot("cosmetics-crowd-spyglass"));
                context.runOnClient(client -> {
                    client.options.keyUse.setDown(false);
                    client.player.stopUsingItem();
                    client.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);
                    client.player.setPos(0, 200, 17);
                });
                context.waitTicks(20);
                System.out.println("Crowd close screenshot: " + context.takeScreenshot("cosmetics-crowd-close-animation-a"));
                context.waitTicks(12);
                System.out.println("Crowd close screenshot: " + context.takeScreenshot("cosmetics-crowd-close-animation-b"));
            }
            if (!BASELINE) context.runOnClient(client -> {
                inspectNativeGeometry();
                var models = (CosmeticModelCache<BlockbenchWingModel>) field(CosmeticsRenderer.class, "MODELS");
                var resident = residentAssets(models);
                long before = ((Number) field(CosmeticsGpuRenderer.class, "instances")).longValue();
                try {
                    CosmeticsRenderer.class.getMethod("releaseRenderBuffers").invoke(null);
                } catch (ReflectiveOperationException error) {
                    throw new AssertionError("Cannot exercise cosmetic resource lifecycle", error);
                }
                require(((java.util.Set<?>)field(CosmeticsGpuRenderer.class,"SHARED_MESHES")).isEmpty(),"GPU meshes released at resource boundary");
                require(field(CosmeticsGpuRenderer.class,"storage")==null,"shared bone staging memory freed at resource boundary");
                restoreResidentAssets(models, resident);
                require(((Number) field(CosmeticsGpuRenderer.class, "instances")).longValue() == before,
                        "Asset preparation does not emit GPU cosmetic instances");
                require(((java.util.Set<?>) field(CosmeticsGpuRenderer.class, "SHARED_MESHES")).isEmpty(),
                        "Asset preparation leaves GPU meshes released");
                require(field(CosmeticsGpuRenderer.class, "storage") == null,
                        "Asset preparation leaves bone staging memory released");
                CosmeticTestRender.renderFrame(client);
                long after = ((Number) field(CosmeticsGpuRenderer.class, "instances")).longValue();
                if (before > 0) require(after > before, "GPU buffers recreated on the next world frame");
                require(com.mojang.blaze3d.systems.RenderSystem.getDevice().getLastDebugMessages().isEmpty(), "world and recreated mesh buffers leave no OpenGL error");
            });
            context.runOnClient(client -> {
                client.player.setPos(0, 200, 17);
                client.options.fov().set(30);
            });
            context.waitTicks(20);
            double[] closeOff = new double[5], closeOn = new double[5];
            for (int round = 0; round < closeOff.length; round++) {
                boolean first = round % 2 == 0;
                double a = context.computeOnClient(client -> measure(client, first));
                double b = context.computeOnClient(client -> measure(client, !first));
                closeOn[round] = first ? a : b;
                closeOff[round] = first ? b : a;
            }
            String closeLine = String.format(Locale.ROOT, "100 players close/zoom: no cosmetics %.3f ms, cosmetics %.3f ms%n",
                    median(closeOff), median(closeOn));
            report.append(closeLine); System.out.print("COSMETICS_CROWD_CLOSE " + closeLine);
            if (!BASELINE) checkRemotePets(context);
            context.runOnClient(client -> {
                try {
                    var path = client.gameDirectory.toPath().resolve("crowd-report.txt");
                    Files.writeString(path, report);
                    System.out.println("Cosmetics crowd report: " + path);
                } catch (Exception error) { throw new AssertionError(error); }
            });
        } finally {
            context.runOnClient(client -> {
                players.clear();
            });
        }
        System.out.println("Cosmetics local regression client checks passed: " + checks);
    }

    private Map<String, CosmeticModelCache.Version> residentAssets(CosmeticModelCache<BlockbenchWingModel> models) {
        var resident = new java.util.LinkedHashMap<String, CosmeticModelCache.Version>();
        for (Object key : ((Map<?, ?>) field(models, "installed")).keySet()) {
            String id = (String) key;
            var version = models.version(id);
            require(version != null && id.equals(version.entry().name()), "Resident model key matches its asset version");
            resident.put(id, version);
        }
        return Map.copyOf(resident);
    }

    private void restoreResidentAssets(CosmeticModelCache<BlockbenchWingModel> models,
                                       Map<String, CosmeticModelCache.Version> resident) {
        for (var asset : resident.entrySet()) {
            var version = asset.getValue();
            var entry = version.entry();
            BlockbenchWingModel model = null;
            try {
                require(asset.getKey().equals(entry.name()) && version.equals(CosmeticModelCache.Version.read(entry)),
                        "Resident asset identity remains unchanged across release");
                model = BlockbenchWingModel.load(entry.file(), entry.textureVariant(), entry.type(), entry.attachmentGroup());
                require(version.equals(CosmeticModelCache.Version.read(entry)), "Resident asset version stays stable during preparation");
                model.registerTextures(Integer.toUnsignedString(entry.hashCode(), 16));
                models.install(version, model);
            } catch (java.io.IOException failure) {
                throw new AssertionError("Cannot prepare resident cosmetic asset " + asset.getKey(), failure);
            } finally {
                if (model != null && models.get(asset.getKey()) != model) model.close();
            }
        }
    }

    private void checkRemotePets(ClientGameTestContext context) {
        context.runOnClient(client -> {
            Theme.getInstance().hideAllOtherCosmetics.setValue(false);
            client.options.fov().set(70);
            for (int index : new int[]{4, 5}) sendPet(index, "cute_arctic_penguin_pet");
        });
        context.waitTicks(6);
        context.runOnClient(client -> {
            var contexts = (Map<?, ?>) field(CosmeticsRenderer.class, "PLAYER_CONTEXTS");
            Object a = field(contexts.get(100_004), "pet"), b = field(contexts.get(100_005), "pet");
            require(a != null && b != null && a != b, "two remote owners use independent companion poses");
        });
        for (int tick = 0; tick < 5; tick++) {
            context.runOnClient(client -> {
                var owner = players.get(4);
                owner.setPos(owner.getX() + .25, owner.getY(), owner.getZ());
            });
            context.waitTicks(1);
        }
        context.runOnClient(client -> {
            var contexts = (Map<?, ?>) field(CosmeticsRenderer.class, "PLAYER_CONTEXTS");
            Object a = field(contexts.get(100_004), "pet"), b = field(contexts.get(100_005), "pet");
            require((float) field(a, "walkWeight") > .1F && (float) field(b, "walkWeight") < .01F,
                    "only the penguin of the moving remote player starts walking: " + field(a, "walkWeight") + ", " + field(b, "walkWeight"));
        });
        System.out.println("Companions: " + context.takeScreenshot("cosmetics-remote-companions"));
        context.runOnClient(client -> {
            sendPet(4, "tiny_fluffy_cloud_dragon_pet");
            sendPet(5, CosmeticsState.NONE);
        });
        context.waitTicks(3);
        Object dragon = context.computeOnClient(client -> {
            var contexts = (Map<?, ?>) field(CosmeticsRenderer.class, "PLAYER_CONTEXTS");
            Object motion = field(contexts.get(100_004), "pet");
            require(((CosmeticsState.CosmeticEntry) field(motion, "active")).name().equals("tiny_fluffy_cloud_dragon_pet")
                    && (float) field(motion, "walkWeight") == 0, "changing a remote pet resets its gait");
            require(field(contexts.get(100_005), "pet") == null, "unequipping releases the other player's pet");
            Theme.getInstance().hideAllOtherCosmetics.setValue(true);
            return motion;
        });
        context.waitTicks(3);
        long lastVisible = context.computeOnClient(client -> {
            long last = (long) field(dragon, "lastFrame");
            require(last < (long) field(CosmeticsRenderer.class, "worldFrame"), "remote cosmetics switch hides pets");
            ((BooleanSetting) Theme.getInstance().get("Hide Pets")).setValue(true);
            Theme.getInstance().hideAllOtherCosmetics.setValue(false);
            return last;
        });
        context.waitTicks(3);
        context.runOnClient(client -> {
            var contexts = (Map<?, ?>) field(CosmeticsRenderer.class, "PLAYER_CONTEXTS");
            require(field(contexts.get(100_004), "pet") == null, "Hide Pets releases the remote pet");
            ((BooleanSetting) Theme.getInstance().get("Hide Pets")).setValue(false);
        });
        context.waitTicks(3);
        context.runOnClient(client -> {
            var contexts = (Map<?, ?>) field(CosmeticsRenderer.class, "PLAYER_CONTEXTS");
            Object pet = field(contexts.get(100_004), "pet");
            require(pet != null && (long) field(pet, "lastFrame") > lastVisible, "visible pets resume following");
        });
    }

    private void sendPet(int index, String id) {
        JsonObject event = new JsonObject();
        event.addProperty("playerUuid", players.get(index).getStringUUID());
        event.addProperty("cosmetic", CosmeticIds.encode(type -> type == CosmeticsState.CosmeticType.PET ? id : null));
        event.addProperty("equipped", !CosmeticsState.NONE.equals(id));
        event.addProperty("updatedAt", System.currentTimeMillis());
        CosmeticsSyncService.getInstance().acceptEvent(event);
    }

    private void spawn(Minecraft client, int count) {
        for (var player : players) client.level.removeEntity(player.getId(), Entity.RemovalReason.DISCARDED);
        players.clear();
        String[] wings = {"angel_wings", "demon_wings", "red_dragon_wings", "butterfly_wings", "snowflake_ice_crystal_wings",
                "midnight_crow_feather_wings", "stained_glass_sunburst_wings", "autumn_maple_leaf_wings"};
        String[] hats = {"frog", "gold_crown", "cat_headphones", "angel", "fur_ushanka_earflap_hat", "astronomer_wizard_hat",
                "oak_acorn_cap_hat", "wrapped_gift_box_hat"};
        for (int i = 0; i < count; i++) {
            UUID uuid = UUID.nameUUIDFromBytes(("phaze-cosmetics-bench-" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            uuid = new UUID((uuid.getMostSignificantBits() & ~0xf000L) | 0x2000L, uuid.getLeastSignificantBits());
            var player = new RemotePlayer(client.level, new GameProfile(uuid, "PhazeBench" + i));
            player.setId(100_000 + i);
            double x = SMALL_GROUP ? client.player.getX() + (i - (count - 1) * .5) * 2.4 : (i % 10 - 4.5) * 2.4;
            double y = SMALL_GROUP ? client.player.getY() : 200;
            double z = SMALL_GROUP ? client.player.getZ() + 6 : 22 + (i / 10) * 2.8;
            player.setPos(x, y, z);
            player.xOld = player.xo = x;
            player.yOld = player.yo = y;
            player.zOld = player.zo = z;
            player.setNoGravity(true); player.setOnGround(true);
            player.setYRot(0); player.setYHeadRot(0); player.setYBodyRot(0);
            client.level.addEntity(player);
            players.add(player);
            JsonObject event = new JsonObject();
            event.addProperty("playerUuid", uuid.toString());
            int index = i;
            event.addProperty("cosmetic", CosmeticIds.encode(type -> switch (type) {
                case WING -> wings[index % wings.length];
                case HAT -> hats[index % hats.length];
                case JACKET, PET, AURA, GLOVES, BOOTS, HAND_EFFECT, TAIL, NECK, HALO -> SMALL_GROUP
                        ? CosmeticsCatalog.entries().stream().filter(entry -> entry.type() == type).skip(index)
                        .findFirst().orElseThrow().id() : null;
                default -> null;
            }));
            event.addProperty("equipped", true);
            event.addProperty("updatedAt", System.currentTimeMillis());
            CosmeticsSyncService.getInstance().acceptEvent(event);
        }
    }

    private static double measure(Minecraft client,boolean equipped){
        Theme.getInstance().hideAllOtherCosmetics.setValue(!equipped);CosmeticsRenderer.resetRenderCosts();
        for(int i=0;i<WARMUP_FRAMES;i++)CosmeticTestRender.renderFrame(client);finishGpu();
        long beforeDraws=CosmeticsGpuRenderer.draws,allocated=ALLOCATIONS.getThreadAllocatedBytes(Thread.currentThread().threadId());
        var thread=java.lang.management.ManagementFactory.getThreadMXBean();long cpuStart=thread.getCurrentThreadCpuTime(),started=System.nanoTime();
        try(var queries=com.mojang.blaze3d.systems.RenderSystem.getDevice().createTimestampQueryPool(2)){
            var startEncoder=com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();startEncoder.writeTimestamp(queries,0);startEncoder.submit();
            for(int i=0;i<MEASURE_FRAMES;i++)CosmeticTestRender.renderFrame(client);
            var endEncoder=com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();endEncoder.writeTimestamp(queries,1);endEncoder.submit();finishGpu();
            double elapsed=(System.nanoTime()-started)/(MEASURE_FRAMES*1e6);
            long cpu=thread.getCurrentThreadCpuTime()-cpuStart,bytes=ALLOCATIONS.getThreadAllocatedBytes(Thread.currentThread().threadId())-allocated;
            long gpu=queries.getValue(1).orElseThrow()-queries.getValue(0).orElseThrow();
            System.out.printf(Locale.ROOT,"Crowd cosmetics=%s %.3f ms/frame, CPU %.3f ms/frame, native GPU timeline %d ticks/frame, %.1f mesh draws/frame, %.1f KiB allocated/frame%n",equipped,elapsed,cpu/(MEASURE_FRAMES*1e6),gpu/MEASURE_FRAMES,(CosmeticsGpuRenderer.draws-beforeDraws)/(double)MEASURE_FRAMES,bytes/(MEASURE_FRAMES*1024.));
            return elapsed;
        }
    }
    private static void finishGpu(){var encoder=com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder();try(var fence=encoder.createFence()){encoder.submit();if(!fence.awaitCompletion(5_000_000_000L))throw new AssertionError("Native GPU fence timed out");}}


    private void checkPoseSharing() {
        if (BASELINE) return;
        long instances = ((Number) field(CosmeticsGpuRenderer.class, "instances")).longValue() - parityInstances;
        long draws = ((Number) field(CosmeticsGpuRenderer.class, "draws")).longValue() - parityDraws;
        if (instances > 0) {
            require(instances > draws * 2, "GPU reuses mesh geometry across players");
            System.out.println("Cosmetic GPU mesh batches: instances=" + instances + ", draws=" + draws);
            return;
        }
        long builds = 0, hits = 0;
        for (Object cached : ((Map<?, ?>) field(field(CosmeticsRenderer.class, "MODELS"),"installed")).values()) {
            Object model = field(cached, "model");
            builds += ((Number) field(model, "sharedPoseBuilds")).longValue();
            hits += ((Number) field(model, "sharedPoseHits")).longValue();
        }
        require(builds > 0 && hits > builds, "crowd reuses more animated batches than it bakes");
        System.out.println("Cosmetic shared pose batches: built=" + builds + ", reused=" + hits);
    }

    private void inspectNativeGeometry() {
        long original = 0, retained = 0;
        long geometryBytes = 0, unsharedBytes = 0;
        for (var entry : CosmeticsState.getInstance().getCatalog()) {
            try {
                var source = com.google.gson.JsonParser.parseString(Files.readString(entry.file())).getAsJsonObject();
                long faces = 0;
                for (var raw : source.getAsJsonArray("elements")) {
                    var cube = raw.getAsJsonObject();
                    if (cube.has("faces")) faces += cube.getAsJsonObject("faces").size();
                }
                var model = BlockbenchWingModel.load(entry.file(), entry.textureVariant(), entry.type(), entry.attachmentGroup());
                long quads = 0;
                for (Object texture : (List<?>) field(model, "staticBatchesByTexture")) for (Object batch : (List<?>) texture) {
                    quads += ((float[]) field(batch, "vertices")).length / 23;
                }
                var unique = new java.util.IdentityHashMap<float[], Boolean>();
                for (String batches : new String[]{"animatedBatchesByTexture", "staticBatchesByTexture"}) {
                    for (Object texture : (List<?>) field(model, batches)) for (Object batch : (List<?>) texture) {
                        float[] data = (float[]) field(batch, "vertices");
                        unsharedBytes += (long) data.length * Float.BYTES;
                        if (unique.put(data, Boolean.TRUE) == null) geometryBytes += (long) data.length * Float.BYTES;
                    }
                }
                model.close();
                require(quads > 0 && quads <= faces, "native loader keeps a valid optimized mesh for " + entry.name());
                if (entry.type() == CosmeticsState.CosmeticType.WING) {
                    System.out.println("Cosmetic native geometry " + entry.name() + ": " + faces + " -> " + quads + " quads");
                }
                original += faces; retained += quads;
            } catch (Exception error) { throw new AssertionError("Native model load failed: " + entry.name(), error); }
        }
        System.out.println("Cosmetic native catalog geometry: " + original + " -> " + retained + " quads");
        System.out.println("Cosmetic immutable geometry RAM: " + geometryBytes + " bytes (two independent sets: " + unsharedBytes + ")");
        long gpuBytes=0;
        for(Object mesh:(java.util.Set<?>)field(CosmeticsGpuRenderer.class,"SHARED_MESHES")){
            var buffer=(com.mojang.renderpearl.api.buffers.GpuBuffer)field(mesh,"vertices");if(buffer!=null)gpuBytes+=buffer.size();
        }
        System.out.println("Cosmetic immutable native GPU geometry="+gpuBytes);

    }

    private void checkDistanceRendering(Minecraft client) {
        var camera = client.gameRenderer.mainCamera();
        var pos = camera.position();
        CosmeticsRenderer.beginWorldFrame(new org.joml.Matrix4f(),
                new org.joml.Matrix4f().perspective((float) Math.PI / 2, 1, .1F, 100), camera, 0);
        try {
            require(CosmeticsRenderer.visibleWorld(pos.x + 10.5, pos.y, pos.z - 10, 1), "keep intersecting bounds");
            require(!CosmeticsRenderer.visibleWorld(pos.x + 13, pos.y, pos.z - 10, 1), "reject outside bounds");
            require(!CosmeticsRenderer.visibleWorld(pos.x, pos.y, pos.z + 20, 12), "reject behind camera");
        } finally {
            CosmeticsRenderer.endWorldFrame();
            // Real frames drain this queue at END_MAIN after label depth capture.
            CosmeticsRenderer.drawLateWorldCosmetics();
        }
        for (int distance : new int[]{24, 48}) {
            var player = new RemotePlayer(client.level, new GameProfile(UUID.randomUUID(), "PhysicsTest"));
            player.setId(-710000 - distance);
            var state = new net.minecraft.client.renderer.entity.state.AvatarRenderState();
            state.walkAnimationSpeed = 1;
            player.setOnGround(true);
            var physics = CosmeticsPhysics.getInstance();
            long step = 1_000_000_000L / (distance == 24 ? 30 : 15);
            long start = 1_000_000_000L;
            double d = distance * distance;
            float a = physics.sampleWorld(player, state, 0, d, start).segmentPitch();
            float b = physics.sampleWorld(player, state, 0, d, start + step / 2).segmentPitch();
            float c = physics.sampleWorld(player, state, 0, d, start + step).segmentPitch();
            require(c > a && Math.abs(b - (a + c) / 2) < (c - a) * .001F, "distant spring interpolates at " + distance);
        }
    }

    private void checkBulkVertices(){
        try{
            var emit=BlockbenchWingModel.class.getDeclaredMethod("emitBatch",float[].class,VertexConsumer.class,PoseStack.Pose.class,int.class,int.class,boolean.class);emit.setAccessible(true);
            for(int quads:new int[]{1,17,257})for(boolean reflected:new boolean[]{false,true}){
                float[] data=new float[quads*23];for(int i=0;i<data.length;i++)data[i]=(float)Math.sin(i*.71)*2;
                var poses=new PoseStack();poses.translate(4.25,-1.5,.375);poses.rotate(com.mojang.math.Axis.YP.rotationDegrees(37));poses.scale(reflected?-.75F:.75F,1.2F,.3F);
                try(var a=new ByteBufferBuilder(32);var b=new ByteBufferBuilder(32)){
                    var expected=new BufferBuilder(a,PrimitiveTopology.QUADS,DefaultVertexFormat.ENTITY);var actual=new BufferBuilder(b,PrimitiveTopology.QUADS,DefaultVertexFormat.ENTITY);
                    require(Class.forName("vorga.phazeclient.mixins.CosmeticsBufferBuilderAccessor").isInstance(actual),"native bulk accessor mixin is applied");
                    for(int pass=0;pass<3;pass++){
                        emit.invoke(null,data,new ForwardingConsumer(expected),poses.last(),0x007000D0,0x8F12AB34,reflected);
                        emit.invoke(null,data,actual,poses.last(),0x007000D0,0x8F12AB34,reflected);
                        for(var out:new VertexConsumer[]{expected,actual})for(int v=0;v<4;v++)out.addVertex(.1F,.2F,.3F).setColor(0x87654321).setUv(.4F,.5F).setUv1(2,3).setUv2(4,5).setNormal(0,1,0);
                    }
                    try(var x=expected.buildOrThrow();var y=actual.buildOrThrow()){
                        var before=x.vertexBuffer();var after=y.vertexBuffer();require(before.remaining()==after.remaining(),"bulk native buffer size and vertex count match scalar path");
                        for(int i=0;i<before.remaining();i++)if(i%36!=35)require(before.get(before.position()+i)==after.get(after.position()+i),"bulk position/color/UV/overlay/light/normal matches scalar byte "+i);
                    }
                }
            }
        }catch(ReflectiveOperationException failure){throw new AssertionError("Native bulk verification failed",failure);}
    }

    private record ForwardingConsumer(VertexConsumer target) implements VertexConsumer{
        public VertexConsumer addVertex(float x,float y,float z){target.addVertex(x,y,z);return this;}
        public VertexConsumer setColor(int r,int g,int b,int a){target.setColor(r,g,b,a);return this;}
        public VertexConsumer setColor(int color){target.setColor(color);return this;}
        public VertexConsumer setUv(float u,float v){target.setUv(u,v);return this;}
        public VertexConsumer setUv1(int u,int v){target.setUv1(u,v);return this;}
        public VertexConsumer setUv2(int u,int v){target.setUv2(u,v);return this;}
        public VertexConsumer setUv3(float u,float v){target.setUv3(u,v);return this;}
        public VertexConsumer setNormal(float x,float y,float z){target.setNormal(x,y,z);return this;}
        public VertexConsumer setLineWidth(float width){target.setLineWidth(width);return this;}
    }

    private void compareGpuPixels(Minecraft client){
        boolean transparency=client.options.improvedTransparency().get();client.options.improvedTransparency().set(true);
        var previousFog=com.mojang.blaze3d.systems.RenderSystem.getShaderFog();
        try(var fog=new net.minecraft.client.renderer.fog.FogRenderer();var saved=vorga.phazeclient.api.system.hud.Render2DState.capture()){
            var render=com.mojang.blaze3d.systems.RenderSystem.class;
            com.mojang.blaze3d.systems.RenderSystem.disableScissorForRenderTypeDraws();
            vorga.phazeclient.testsupport.ClientGpu.useOrtho(new org.joml.Matrix4f().setOrtho(-4,4,-2.25F,2.25F,-100,100,com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().isZZeroToOne()),false);
            com.mojang.blaze3d.systems.RenderSystem.getModelViewStack().identity();
            com.mojang.blaze3d.systems.RenderSystem.setShaderFog(fog.getBuffer(net.minecraft.client.renderer.fog.FogRenderer.FogMode.NONE));
            client.gameRenderer.lighting().setupFor(com.mojang.blaze3d.platform.Lighting.Entry.LEVEL);
            for(String name:SMALL_GROUP?new String[]{"runic_wrist_rings","glowing_blue_comet_tail","void_rings","glass_snowglobe_pet"}
                    :new String[]{"angel_wings","butterfly_wings","demon_wings","frog","red_dragon_wings","abyssal_jellyfish_wings","clockwork_brass_wings","snowflake_ice_crystal_wings","stained_glass_sunburst_wings","astral_constellation_wings","emerald_peacock_fan_tail","glass_snowglobe_pet","pastel_pink_pleated_hoodie","pastel_blue_goth_mitts","pastel_pink_platform_stockings","void_rings"}){
                var entry=CosmeticsState.getInstance().resolveEntry(name);var model=BlockbenchWingModel.load(entry.file(),entry.textureVariant(),entry.type(),entry.attachmentGroup());
                List<com.mojang.renderpearl.api.textures.GpuTexture> textures=new ArrayList<>();
                try{
                    model.registerTextures("gpu-local-parity-"+name);
                    for(Object texture:(List<?>)field(model,"textures")){var id=(net.minecraft.resources.Identifier)field(texture,"id");if(id!=null)textures.add(client.getTextureManager().getTexture(id).getTextureView().texture());}
                    if(name.equals("angel_wings")){
                        var copy=BlockbenchWingModel.load(entry.file(),entry.textureVariant(),entry.type(),entry.attachmentGroup());
                        var first=((List<?>)field(model,"textures")).getFirst();var id=(net.minecraft.resources.Identifier)field(first,"id");var image=client.getTextureManager().getTexture(id).getTextureView().texture();
                        try{
                            copy.registerTextures("duplicate-"+name);require(id.equals(field(((List<?>)field(copy,"textures")).getFirst(),"id")),"identical images share native texture");
                            model.animate("idle",.1875);copy.animate("idle",.1875);
                            try(var original=captureModel(client,model,new PoseStack(),0x00F000F0,CosmeticsRenderer.STATIC_POSE,true,0,entry.type());var duplicate=captureModel(client,copy,new PoseStack(),0x00F000F0,CosmeticsRenderer.STATIC_POSE,true,0,entry.type())){
                                var owned=(Map<?,?>)field(model,"gpuMeshes");var shared=(Map<?,?>)field(copy,"gpuMeshes");
                                require(!owned.isEmpty()&&owned.values().stream().anyMatch(a->shared.values().stream().anyMatch(c->c==a)),"identical models reuse native GPU mesh");
                            }
                        }finally{copy.close();}
                        require(!image.isClosed(),"closing one texture owner preserves other");
                    }
                    for(int scenario=0;scenario<10;scenario++){
                        double time=(scenario&1)==0?.1875:1.48;int light=scenario<2?0x00F000F0:0x007000D0;model.animate("idle",time);
                        var poses=new PoseStack();poses.rotate(com.mojang.math.Axis.YP.rotationDegrees(22));poses.rotate(com.mojang.math.Axis.XP.rotationDegrees(-12));if(scenario>=2)poses.scale(-.8F,1.25F,.6F);model.transformToAttachment(poses,0,0,0,1,false,0);
                        var pose=switch(scenario){case 0,1->CosmeticsRenderer.STATIC_POSE;case 2,3->new CosmeticsPhysics.Pose(4.5F,-8.25F,.6F,.2F,0);case 4,5->new CosmeticsPhysics.Pose(-6,2,0,0,.55F);case 6,7->new CosmeticsPhysics.Pose(6,-4,0,0,1);default->new CosmeticsPhysics.Pose(4.5F,-8.25F);};
                        try(var cpu=captureModel(client,model,poses,light,pose,false,scenario,entry.type());var gpu=captureModel(client,model,poses,light,pose,true,scenario,entry.type())){
                            int visible=0,changed=0;for(int y=0;y<cpu.getHeight();y++)for(int x=0;x<cpu.getWidth();x++){int a=cpu.getPixel(x,y),c=gpu.getPixel(x,y);if((a&0xFFFFFF)!=0||(c&0xFFFFFF)!=0)visible++;int delta=0;for(int shift=0;shift<32;shift+=8)delta=Math.max(delta,Math.abs((a>>>shift&255)-(c>>>shift&255)));if(delta>5)changed++;}
                            System.out.println("Cosmetic native GPU local parity "+name+" scenario="+scenario+" visible="+visible+" changed>5="+changed);
                            cpu.writeToFile(client.gameDirectory.toPath().resolve("parity-"+name+"-"+scenario+"-cpu.png"));gpu.writeToFile(client.gameDirectory.toPath().resolve("parity-"+name+"-"+scenario+"-gpu.png"));
                            require(visible>100&&changed<visible*.015+8,"GPU geometry,UV,light matches native CPU output: "+name);
                        }
                    }
                }finally{model.close();for(var texture:textures)require(texture.isClosed(),"last owner frees uploaded native texture");}
            }
        }catch(java.io.IOException error){throw new AssertionError("Native GPU local pixel comparison",error);}finally{com.mojang.blaze3d.systems.RenderSystem.setShaderFog(previousFog);client.options.improvedTransparency().set(transparency);}
    }

    private void checkGpuIndexRanges() {
        var client = Minecraft.getInstance();
        var id = net.minecraft.resources.Identifier.fromNamespaceAndPath("phaze", "test/cosmetic_index_white");
        var image = new com.mojang.blaze3d.platform.NativeImage(1, 1, true);
        image.setPixel(0, 0, -1);
        client.getTextureManager().register(id, new net.minecraft.client.renderer.texture.DynamicTexture(() -> "Cosmetics index boundary", image));
        try {
            for (int quads : new int[]{16384, 16385}) {
                var sequential = com.mojang.blaze3d.systems.RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
                var indices = sequential.getBuffer(quads * 6);
                require(indices.size() >= (long) quads * 6 * sequential.type().bytes, "large native index buffer covers every quad");
                require(quads <= 16384 || sequential.type() == com.mojang.renderpearl.api.pipeline.IndexType.INT,
                        "65536th vertex is not truncated to16bits");
                // The final visible quad must be indexed through the production palette mesh upload/draw.
                float[] vertices = new float[quads * 23];
                for (int q = 0; q < quads; q++) {
                    for (int v = 0; v < 4; v++) {
                        int at = q * 23 + v * 5;
                        vertices[at] = ((v == 1 || v == 2) ? 76 : 20) + (q == quads - 1 ? 0 : 10000);
                        vertices[at + 1] = (v >= 2 ? 76 : 20) + (q == quads - 1 ? 0 : 10000);
                    }
                    vertices[q * 23 + 22] = 1;
                }
                var mesh = CosmeticsGpuRenderer.acquire(List.of(new BlockbenchWingModel.GeometryBatch(List.of(), 1, vertices, true)));
                var out = new CosmeticTestRender(true);
                var type = net.minecraft.client.renderer.rendertype.RenderTypes.entityCutout(id);
                var target = vorga.phazeclient.testsupport.ClientGpu.framebuffer("index boundary", 96, 96, true);
                long instances = CosmeticsGpuRenderer.instances;
                try (var saved = vorga.phazeclient.api.system.hud.Render2DState.capture()) {
                    vorga.phazeclient.testsupport.ClientGpu.clear(target, 0xFF000000);
                    CosmeticTestRender.clearDepth(target);
                    vorga.phazeclient.testsupport.ClientGpu.useOrtho(vorga.phazeclient.testsupport.ClientGpu.orthoYUp(96, 96), false);
                    var instance = new CosmeticsGpuRenderer.Instance(mesh,
                            (pose, palette) -> CosmeticsGpuRenderer.bone(palette, pose.pose(), pose.normal(), 15728880, 1, 1, false, false),
                            (pose, consumer) -> { throw new AssertionError("Index boundary must execute the production palette draw"); });
                    out.submitCustomGeometry(new PoseStack(), type, instance);
                    // Keep the native world dispatcher frame leased while the actual late pass renders.
                    // Sharing that dispatcher here reproduces the observed PreparedFrame-already-in-use crash.
                    try (var mainFrame = client.gameRenderer.featureRenderDispatcher().prepareFrame(new net.minecraft.client.renderer.SubmitNodeStorage());
                         var latePass = new CosmeticWorldPass(client)) {
                        latePass.draw(out, CosmeticTestRender.target(target));
                    }
                    byte[] pixels = vorga.phazeclient.testsupport.ClientGpu.readRgba(target);
                    int visible = 0;
                    for (int i = 0; i < pixels.length; i += 4) if ((pixels[i] & 255) > 128) visible++;
                    require(CosmeticsGpuRenderer.instances > instances, "large palette mesh executes native instancing");
                    require(visible > 100, "native GPU renders last quad across16/32bit boundary");
                } finally { out.close(); target.close(); mesh.close(); CosmeticsGpuRenderer.endFrame(); }
            }
            require(com.mojang.blaze3d.systems.RenderSystem.getDevice().getLastDebugMessages().isEmpty(),
                    "native large index draws produce no backend validation error");
        } finally { client.getTextureManager().release(id); }
    }

    private static com.mojang.blaze3d.platform.NativeImage captureModel(Minecraft client,BlockbenchWingModel model,PoseStack poses,
            int light,CosmeticsPhysics.Pose pose,boolean gpu,int scenario,CosmeticsState.CosmeticType type){
        var projection=com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrixBuffer();var fog=com.mojang.blaze3d.systems.RenderSystem.getShaderFog();var lights=com.mojang.blaze3d.systems.RenderSystem.getShaderLights();var view=com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy();
        long instances=CosmeticsGpuRenderer.instances;
        var target=vorga.phazeclient.testsupport.ClientGpu.framebuffer("local cosmetic regression",client.getWindow().getWidth(),client.getWindow().getHeight(),true);
        try(var output=new CosmeticTestRender(gpu)){
            vorga.phazeclient.testsupport.ClientGpu.clear(target,0xFF000000);CosmeticTestRender.clearDepth(target);
            emitScene(model,poses,output,light,pose,scenario,type);output.draw(target);
            if(gpu&&CosmeticsGpuRenderer.instances<=instances)throw new AssertionError("Native GPU positive control emitted no instances");
            if(com.mojang.blaze3d.systems.RenderSystem.getProjectionMatrixBuffer()!=projection||com.mojang.blaze3d.systems.RenderSystem.getShaderFog()!=fog||com.mojang.blaze3d.systems.RenderSystem.getShaderLights()!=lights||!com.mojang.blaze3d.systems.RenderSystem.getModelViewMatrixCopy().equals(view))throw new AssertionError("Native GPU changed caller uniform/transform state");
            return vorga.phazeclient.testsupport.ClientGpu.screenshot(target);
        }finally{CosmeticsGpuRenderer.endFrame();target.close();}
    }

    private static void emitScene(BlockbenchWingModel model,PoseStack matrices,net.minecraft.client.renderer.SubmitNodeCollector consumers,
            int light,CosmeticsPhysics.Pose pose,int scenario,CosmeticsState.CosmeticType type){
        if(type==CosmeticsState.CosmeticType.JACKET||type==CosmeticsState.CosmeticType.GLOVES||type==CosmeticsState.CosmeticType.BOOTS||type==CosmeticsState.CosmeticType.HAND_EFFECT){
            boolean legs=type==CosmeticsState.CosmeticType.BOOTS,slim=!legs&&(scenario&1)!=0;
            if(type==CosmeticsState.CosmeticType.JACKET)model.renderBodyAttachment("body_attachment",matrices,consumers,light);
            for(int side:new int[]{-1,1}){matrices.pushPose();try{matrices.translate(side*(legs?.21:.44),0,0);model.renderLimb((side<0?"right":"left")+(legs?"_leg_attachment":"_arm_attachment"),matrices,consumers,light,slim);}finally{matrices.popPose();}}
        }else if(scenario<4)model.render(matrices,consumers,light,pose,matrices.last());
        else for(int i=0;i<24;i++){
            var tiled=new PoseStack();tiled.translate((i%6-2.5)*1.1,(i/6-1.5)*.9,0);tiled.scale(.23F,.23F,.23F);tiled.last().pose().mul(matrices.last().pose());tiled.last().normal().mul(matrices.last().normal());
            model.animate("idle",.037*i+((scenario&1)==0?.1875:1.48));float threshold=(scenario&2)==0||i%3==0?0:.08F;
            if(scenario==9){float boundary=Math.scalb(1F,i%4-6);threshold=i%2==0?boundary:Math.nextUp(boundary);}
            model.render(tiled,consumers,i%2==0?light:0x004000A0,i%2==0?pose:new CosmeticsPhysics.Pose(i*.3F,-i*.25F),tiled.last(),threshold);
        }
    }




    private static Object field(Object target, String name) {
        try {
            Class<?> type = target instanceof Class<?> clazz ? clazz : target.getClass();
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(target instanceof Class<?> ? null : target);
        } catch (Exception error) { throw new AssertionError(error); }
    }

    private static void setField(Object target, String name, Object value) {
        try {
            Class<?> type = target instanceof Class<?> clazz ? clazz : target.getClass();
            Field field = type.getDeclaredField(name);
            field.setAccessible(true);
            field.set(target instanceof Class<?> ? null : target, value);
        } catch (Exception error) { throw new AssertionError(error); }
    }

    private static net.minecraft.client.KeyMapping logicalZoomKey() {
        try {
            return (net.minecraft.client.KeyMapping) field(Class.forName("com.logicalgeekboy.logical_zoom.LogicalZoom"), "keyBinding");
        } catch (ClassNotFoundException error) {
            throw new AssertionError("Loaded zoom mod could not be inspected", error);
        }
    }

    private static double median(double[] values) { double[] sorted = values.clone(); Arrays.sort(sorted); return sorted[sorted.length / 2]; }
    private void require(boolean condition, String message) { checks++; if (!condition) throw new AssertionError(message); }
}
