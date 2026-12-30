package vorga.phazeclient.test.irisprobe;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.api.v0.IrisApi;
import vorga.phazeclient.implement.features.modules.world.ChunkAnimator;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** Additional opt-in game test; the existing PortSmokeClientTest registration is preserved. */
public final class IrisActivePackClientTest implements FabricClientGameTest {
    private static final String PACK = "Phaze-Iris-Native-Probe";

    @Override
    public void runTest(ClientGameTestContext context) {
        if (!Boolean.getBoolean("phaze.port.irisActiveProbe")) return;
        // This branch is outside the Iris-dependent implementation so base smoke does not resolve Iris APIs.
        ProbeSourceChecks.require(FabricLoader.getInstance().isModLoaded("iris")
                && FabricLoader.getInstance().isModLoaded("sodium"), "Active-pack probe requires authentic Iris and Sodium");
        runActive(context);
    }

    private static void runActive(ClientGameTestContext context) {
        Path sandbox = IrisProbeRecorder.sandbox();
        Path configDir = FabricLoader.getInstance().getConfigDir().toAbsolutePath().normalize();
        ProbeSourceChecks.require(configDir.equals(sandbox.resolve("config")), "Refusing to change config outside the test sandbox: " + configDir);
        Path config = configDir.resolve("iris.properties");
        // Install the original classpath fixture only inside the guarded, explicitly opted-in sandbox.
        Path packs = context.computeOnClient(client -> Iris.getShaderpacksDirectory().toAbsolutePath().normalize());
        ProbeSourceChecks.require(packs.equals(sandbox.resolve("shaderpacks")), "Iris shaderpacks directory escapes test sandbox: " + packs);
        ProbePackFixture.install(sandbox, packs);
        for (String file : new String[]{"gbuffers_terrain.vsh", "gbuffers_terrain.fsh", "final.vsh", "final.fsh"}) {
            ProbeSourceChecks.require(Files.isRegularFile(packs.resolve(PACK).resolve("shaders").resolve(file)), "Missing prepared original pack file " + file);
        }
        context.waitFor(client -> client.gui.overlay() == null && client.level == null);
        SavedConfig saved = SavedConfig.read(config);
        AnimatorState animator = context.computeOnClient(client -> {
            ChunkAnimator a = ChunkAnimator.getInstance();
            return new AnimatorState(a.isEnabled(), a.animationType.getSelected(), a.duration.getValue());
        });
        IrisState iris = context.computeOnClient(client -> new IrisState(Iris.getIrisConfig().areShadersEnabled(),
                Iris.getIrisConfig().getShaderPackName().orElse(null)));
        Throwable failure = null;
        try {
            saved.activate();
            context.runOnClient(client -> {
                IrisProbeRecorder.begin();
                reload();
                verifyActive(false);
                ChunkAnimator a = ChunkAnimator.getInstance();
                a.animationType.setSelected("Scale");
                a.duration.setValue(5000);
                a.setStateSilent(true);
            });
            try (var world = context.worldBuilder().create()) {
                context.waitFor(client -> client.player != null && client.level != null && client.gui.overlay() == null);
                world.getServer().runCommand("gamemode creative @a");
                world.getServer().runCommand("fill -8 78 0 8 87 0 minecraft:stone");
                world.getServer().runCommand("fill -8 79 -8 8 87 -1 minecraft:air");
                world.getServer().runCommand("fill -8 78 -8 8 78 -1 minecraft:stone");
                world.getServer().runCommand("tp @a 0.0 80.0 -4.0 0 0");
                context.waitFor(client -> client.player != null && Math.abs(client.player.getZ() + 4) < .01
                        && client.level.getBlockState(new net.minecraft.core.BlockPos(0, 82, 0)).is(net.minecraft.world.level.block.Blocks.STONE));
                context.waitTicks(100);
                System.out.println("Iris active-pack evidence screenshot (no visual PASS asserted): " + context.takeScreenshot("iris-active-native-evidence"));
                context.runOnClient(client -> {
                    verifyActive(true);
                    ProbeNativeContract.verifyFreshBindOrder(sandbox);
                    IrisProbeRecorder.requireCompileBindUniformGate();
                });
            }
        } catch (RuntimeException | Error error) {
            failure = error;
            try { IrisProbeRecorder.writeReport(error); }
            catch (RuntimeException | Error reportError) { error.addSuppressed(reportError); }
            throw error;
        } finally {
            IrisProbeRecorder.restoring();
            try {
                saved.restore();
                try {
                    context.runOnClient(client -> {
                        ChunkAnimator a = ChunkAnimator.getInstance();
                        a.animationType.setSelected(animator.type);
                        a.duration.setValue(animator.duration);
                        a.setStateSilent(animator.enabled);
                        Iris.getIrisConfig().setShadersEnabled(iris.enabled);
                        Iris.getIrisConfig().setShaderPackName(iris.pack);
                        reload();
                    });
                } finally {
                    // Native initialize() can serialize normalized defaults, even when reload later fails.
                    saved.restore();
                    saved.assertRestored();
                }
                IrisProbeRecorder.restored();
                System.out.println("Iris active-pack sandbox configuration restored byte-for-byte");
            } catch (RuntimeException | Error restoreError) {
                try { IrisProbeRecorder.writeReport(restoreError); }
                catch (RuntimeException | Error reportError) { restoreError.addSuppressed(reportError); }
                if (failure != null) failure.addSuppressed(restoreError);
                else throw restoreError;
            }
        }
    }

    private static void reload() {
        try { Iris.reload(); }
        catch (IOException e) { throw new AssertionError("Actual native Iris reload failed", e); }
    }

    private static void verifyActive(boolean requirePipeline) {
        String version = FabricLoader.getInstance().getModContainer("iris").orElseThrow().getMetadata().getVersion().getFriendlyString();
        ProbeSourceChecks.require(version.startsWith("1.12.3"), "Observer reviewed for authentic Iris1.12.3, got " + version);
        ProbeSourceChecks.require(Iris.getIrisConfig().areShadersEnabled(), "Native Iris shaders disabled");
        ProbeSourceChecks.require(Iris.getIrisConfig().getShaderPackName().orElse("").equals(PACK), "Native config selected another pack");
        ProbeSourceChecks.require(Iris.getCurrentPack().isPresent() && Iris.getCurrentPackName().equals(PACK), "Original probe pack was not loaded");
        ProbeSourceChecks.require(!Iris.isFallback(), "Iris fell back from the real pack");
        if (requirePipeline) {
            ProbeSourceChecks.require(IrisApi.getInstance().isShaderPackInUse(), "Iris API reports no active shaderpack in world");
            ProbeSourceChecks.require(Iris.getPipelineManager().getPipeline().isPresent(), "No actual native world pipeline");
            IrisProbeRecorder.activePack(PACK, version, Iris.getPipelineManager().getPipeline().orElseThrow().getClass().getName());
            System.out.println("Iris active-pack verified: " + PACK + ", Iris=" + version + ", pipeline="
                    + Iris.getPipelineManager().getPipeline().orElseThrow().getClass().getName());
        }
    }

    private record AnimatorState(boolean enabled, String type, float duration) {}
    private record IrisState(boolean enabled, String pack) {}

    /** Exact-byte rollback is necessary: native Iris.reload() calls IrisConfig.initialize(). */
    private record SavedConfig(Path path, byte[] original) {
        static SavedConfig read(Path path) {
            try { return new SavedConfig(path, Files.exists(path) ? Files.readAllBytes(path) : null); }
            catch (IOException e) { throw new AssertionError("Cannot snapshot sandbox Iris config", e); }
        }
        void activate() {
            try {
                Properties properties = new Properties();
                if (original != null) properties.load(new ByteArrayInputStream(original));
                properties.setProperty("enableShaders", "true");
                properties.setProperty("shaderPack", PACK);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                properties.store(bytes, "Temporary ORIGINAL Phaze active-pack probe; restored in finally");
                Files.createDirectories(path.getParent());
                Files.write(path, bytes.toByteArray());
            } catch (IOException e) { throw new AssertionError("Cannot activate sandbox Iris config", e); }
        }
        void restore() {
            try {
                if (original != null) Files.write(path, original);
                else Files.deleteIfExists(path);
            } catch (IOException e) { throw new AssertionError("Cannot restore sandbox Iris config", e); }
        }
        void assertRestored() {
            try {
                ProbeSourceChecks.require(original == null ? !Files.exists(path)
                        : java.util.Arrays.equals(original, Files.readAllBytes(path)), "Sandbox config rollback mismatch");
            } catch (IOException e) { throw new AssertionError("Cannot verify sandbox config rollback", e); }
        }
    }
}
