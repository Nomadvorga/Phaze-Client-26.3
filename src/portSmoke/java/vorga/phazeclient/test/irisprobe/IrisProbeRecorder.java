package vorga.phazeclient.test.irisprobe;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import net.fabricmc.loader.api.FabricLoader;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import vorga.phazeclient.api.system.colorcorrection.WorldColorCorrectionController;
import vorga.phazeclient.implement.chunkanimator.SodiumSectionAnimBuffer;
import vorga.phazeclient.implement.features.modules.world.ChunkAnimator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** All positive GPU evidence originates in the native GL call observers. */
public final class IrisProbeRecorder {
    private static final Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();
    private static final Gson LINE = new GsonBuilder().disableHtmlEscaping().create();
    private static final IdentityHashMap<Object, Program> PROGRAMS = new IdentityHashMap<>();
    private static final String SESSION = "session-" + ProcessHandle.current().pid() + "-"
            + ProcessHandle.current().info().startInstant().orElseThrow().toEpochMilli();
    private static int nextId, epoch;
    private static String phase = "startup";
    private static String outcome = "NOT_VERIFIED";
    private static String failure;
    private static Map<String, String> activePack;
    private static boolean configurationRestored;

    private IrisProbeRecorder() {}

    public static Path sandbox() {
        Path root = FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize();
        ProbeSourceChecks.require(root.endsWith(Path.of("build", "port-smoke-client")), "Active probe requires build/port-smoke-client sandbox, got " + root);
        return root;
    }

    private static Path output() {
        Path result = sandbox().resolve("iris-active-evidence").resolve(SESSION);
        try { Files.createDirectories(result); }
        catch (IOException e) { throw new AssertionError("Cannot create sandbox evidence directory", e); }
        return result;
    }

    public static synchronized void begin() {
        epoch++;
        phase = "active-pack-native";
        outcome = "NOT_VERIFIED";
        failure = null;
        activePack = null;
        configurationRestored = false;
        event(Map.of("event", "begin", "epoch", epoch, "phase", phase));
    }

    public static synchronized void activePack(String name, String version, String pipeline) {
        activePack = Map.of("name", name, "irisVersion", version, "pipeline", pipeline);
        event(Map.of("event", "active-pack-api-confirmed", "state", activePack));
    }

    public static synchronized void restoring() { phase = "restoring-sandbox"; }

    public static synchronized void restored() {
        configurationRestored = true;
        writeReport(null);
    }

    public static synchronized void source(Object owner, String name, int program, int shader, String source) {
        Program p = PROGRAMS.computeIfAbsent(owner, ignored -> new Program(++nextId, epoch, name, program));
        int stage = GL20.glGetShaderi(shader, GL20.GL_SHADER_TYPE);
        String nativeStored = GL20.glGetShaderSource(shader);
        Shader s = new Shader(shader, stageName(stage), source, source.equals(nativeStored));
        p.shaders.put(shader, s);
        String filename = String.format("%04d-%s-%s-%d.glsl", p.captureId, name.replaceAll("[^A-Za-z0-9_.-]", "_"), s.stage, shader);
        s.file = filename;
        try { Files.writeString(output().resolve(filename), source, StandardCharsets.UTF_8); }
        catch (IOException e) { throw new AssertionError("Cannot preserve actual glShaderSource argument", e); }
        event(Map.of("event", "source", "captureId", p.captureId, "name", name, "program", program,
                "shader", shader, "stage", s.stage, "sha256", s.sha256, "driverSourceMatches", s.driverSourceMatches, "file", filename));
    }

    public static synchronized void compiled(Object owner, int shader) {
        Shader s = program(owner).shaders.get(shader);
        ProbeSourceChecks.require(s != null, "Compile observed without real glShaderSource");
        s.compileObserved = true;
        s.compileStatus = GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS);
        s.compileLog = GL20.glGetShaderInfoLog(shader);
        event(Map.of("event", "compile", "captureId", program(owner).captureId, "shader", shader,
                "status", s.compileStatus, "log", s.compileLog));
    }

    public static synchronized void linked(Object owner, int id) {
        Program p = program(owner);
        ProbeSourceChecks.require(p.program == id, "Linked program differs from actual constructor program");
        p.linkObserved = true;
        p.linkStatus = GL20.glGetProgrami(id, GL20.GL_LINK_STATUS);
        p.linkLog = GL20.glGetProgramInfoLog(id);
        event(Map.of("event", "link", "captureId", p.captureId, "program", id, "status", p.linkStatus, "log", p.linkLog));
    }

    public static synchronized void bound(Object owner, String name, int id) {
        Program p = PROGRAMS.get(owner);
        ProbeSourceChecks.require(p != null && p.program == id && p.name.equals(name), "Native bind has no matching observed constructor");
        p.bindCount++;
        if (p.epoch != epoch || !phase.equals("active-pack-native") || !p.nativeTerrain()) return;
        // Once a complete positive sample exists, no per-draw GPU synchronization is necessary.
        if (p.binds.stream().anyMatch(Bind::valid)) return;
        if (p.bindCount > 128 && p.bindCount % 32 != 0) return;
        Bind b = new Bind();
        b.phase = phase;
        b.currentProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        b.currentMatches = b.currentProgram == id;
        b.linkStillValid = GL20.glGetProgrami(id, GL20.GL_LINK_STATUS) == GL11.GL_TRUE;
        for (var target : new WorldColorCorrectionController.Target[]{WorldColorCorrectionController.Target.BLOCKS, WorldColorCorrectionController.Target.FLUIDS}) {
            String prefix = target == WorldColorCorrectionController.Target.BLOCKS ? "PhazeBlock" : "PhazeFluid";
            boolean active = WorldColorCorrectionController.isTargetActive(target);
            float alpha = WorldColorCorrectionController.supportsAlpha(target) ? WorldColorCorrectionController.getAlpha(target) : 1;
            float[] color = active ? new float[]{WorldColorCorrectionController.getRed(target), WorldColorCorrectionController.getGreen(target), WorldColorCorrectionController.getBlue(target), alpha} : new float[]{1, 1, 1, 1};
            float[] params = active ? new float[]{WorldColorCorrectionController.getSaturation(target), WorldColorCorrectionController.getBrightness(target), 1, 0} : new float[]{1, 0, 0, 0};
            b.uniforms.put(prefix + "Color", uniform(id, prefix + "Color", color));
            b.uniforms.put(prefix + "Params", uniform(id, prefix + "Params", params));
        }
        ChunkAnimator animator = ChunkAnimator.getInstance();
        float[] direction = animator.frameDirection();
        b.uniforms.put("u_PhazeChunkAnimParams", uniform(id, "u_PhazeChunkAnimParams",
                new float[]{direction[0], direction[1], direction[2], animator.nativeAnimationModeIndex()}));
        b.samplerLocation = GL20.glGetUniformLocation(id, "u_PhazeChunkAnim");
        if (b.samplerLocation >= 0) {
            b.samplerUnit = GL20.glGetUniformi(id, b.samplerLocation);
            int limit = GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS);
            if (b.samplerUnit >= 0 && b.samplerUnit < limit) {
                int oldUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
                try {
                    GL13.glActiveTexture(GL13.GL_TEXTURE0 + b.samplerUnit);
                    b.texture = GL11.glGetInteger(GL31.GL_TEXTURE_BINDING_BUFFER);
                    if (b.texture > 0) {
                        b.buffer = GL11.glGetTexLevelParameteri(GL31.GL_TEXTURE_BUFFER, 0, GL31.GL_TEXTURE_BUFFER_DATA_STORE_BINDING);
                        b.texels = GL11.glGetTexLevelParameteri(GL31.GL_TEXTURE_BUFFER, 0, GL11.GL_TEXTURE_WIDTH);
                        b.internalFormat = GL11.glGetTexLevelParameteri(GL31.GL_TEXTURE_BUFFER, 0, GL11.GL_TEXTURE_INTERNAL_FORMAT);
                    }
                } finally { GL13.glActiveTexture(oldUnit); }
            }
        }
        if (SodiumSectionAnimBuffer.buffer() instanceof GlBuffer buffer) b.expectedBuffer = buffer.handle();
        b.scaleMode3 = animator.nativeAnimationModeIndex() == 3;
        p.binds.add(b);
        // Bound memory in a deliberately failing run; preserve earliest diagnostics and recent samples.
        if (p.binds.size() > 16) p.binds.remove(8);
        event(Map.of("event", "bind", "captureId", p.captureId, "program", id, "sample", b));
    }

    public static synchronized void requireCompileBindUniformGate() {
        ProbeSourceChecks.require(activePack != null, "No active-pack API/nonfallback pipeline confirmation");
        List<String> rejected = new ArrayList<>();
        for (Program p : PROGRAMS.values()) {
            if (p.epoch != epoch || !p.nativeTerrain()) continue;
            try {
                Shader vertex = p.stage("VERTEX"), fragment = p.stage("FRAGMENT");
                ProbeSourceChecks.require(vertex != null && fragment != null, "No vertex/fragment stage pair");
                ProbeSourceChecks.require(p.linkObserved && p.linkStatus == GL11.GL_TRUE, "Actual native link did not succeed");
                for (Shader s : p.shaders.values()) {
                    ProbeSourceChecks.require(s.driverSourceMatches && s.compileObserved && s.compileStatus == GL11.GL_TRUE,
                            "Actual source/compile failed for " + s.stage + ": " + s.compileLog);
                }
                ProbeSourceChecks.require(p.bindCount > 0, "Linked program was never bound");
                ProbeSourceChecks.require(p.binds.stream().anyMatch(Bind::valid), "No native bind with current-program, opaque block uniforms, native Scale3 and actual section-buffer texture evidence");
                ProbeSourceChecks.require(p.name.toLowerCase(java.util.Locale.ROOT).contains("terrain"), "Unexpected authentic program name (inspect report): " + p.name);
                ProbeSourceChecks.require(p.epoch == epoch, "Stale program from before active-pack reload");
                ProbeSourceChecks.requireTerrainPair(vertex.source, fragment.source);
                outcome = "COMPILE_LINK_BIND_UNIFORMS_PASS";
                event(Map.of("event", "gate-pass", "captureId", p.captureId, "name", p.name, "program", p.program));
                writeReport(null);
                System.out.println("Iris active-pack native compile/link/bind/uniforms PASS: name=" + p.name + ", program=" + p.program + ", stages=VERTEX,FRAGMENT, captureId=" + p.captureId);
                System.out.println("Iris active-pack uniform scope: opaque block color/params + native section sampler/Scale3; fluid locations recorded, fluid rendering NOT_VERIFIED");
                System.out.println("Iris active-pack tint/Scale visual gate NOT_VERIFIED (screenshots are evidence only)");
                return;
            } catch (AssertionError e) { rejected.add("captureId=" + p.captureId + " name=" + p.name + ": " + e.getMessage()); }
        }
        throw new AssertionError("No actual native terrain program passed active-pack gate. Candidates: " + rejected
                + "; observedPrograms=" + PROGRAMS.size() + "; inspect " + output());
    }

    public static synchronized void writeReport(Throwable error) {
        if (error != null) { failure = error.toString(); outcome = "FAILED"; }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("schema", 1);
        report.put("epoch", epoch);
        report.put("outcome", outcome);
        report.put("failure", failure);
        report.put("session", SESSION);
        report.put("activePack", activePack);
        report.put("sandboxConfigurationRestored", configurationRestored);
        report.put("visualTintScale", "NOT_VERIFIED");
        report.put("uniformGateScope", "Opaque block color/params and native section sampler/Scale3. Optional active fluid uniforms must match; optimized-out fluid uniforms do not establish fluid coverage.");
        report.put("programs", PROGRAMS.values().stream().sorted(java.util.Comparator.comparingInt(p -> p.captureId)).toList());
        try { Files.writeString(output().resolve("report.json"), JSON.toJson(report), StandardCharsets.UTF_8); }
        catch (IOException e) { throw new AssertionError("Cannot save native GPU evidence report", e); }
    }

    private static Uniform uniform(int program, String name, float[] expected) {
        Uniform u = new Uniform();
        u.location = GL20.glGetUniformLocation(program, name);
        u.expected = expected;
        u.actual = new float[4];
        if (u.location >= 0) GL20.glGetUniformfv(program, u.location, u.actual);
        return u;
    }

    private static Program program(Object owner) {
        Program p = PROGRAMS.get(owner);
        ProbeSourceChecks.require(p != null, "Actual GL status observed without source capture");
        return p;
    }

    private static void event(Map<String, ?> event) {
        try { Files.writeString(output().resolve("events.ndjson"), LINE.toJson(event) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND); }
        catch (IOException e) { throw new AssertionError("Cannot save actual GL event", e); }
    }

    private static String stageName(int stage) {
        return switch (stage) {
            case 35633 -> "VERTEX";
            case 35632 -> "FRAGMENT";
            case 36313 -> "GEOMETRY";
            case 36488 -> "TESS_CONTROL";
            case 36487 -> "TESS_EVAL";
            case 37305 -> "COMPUTE";
            default -> "UNKNOWN_" + stage;
        };
    }

    private static final class Program {
        final int captureId, epoch, program;
        final String name;
        final Map<Integer, Shader> shaders = new LinkedHashMap<>();
        final List<Bind> binds = new ArrayList<>();
        int bindCount, linkStatus;
        boolean linkObserved;
        String linkLog;
        Program(int captureId, int epoch, String name, int program) { this.captureId = captureId; this.epoch = epoch; this.name = name; this.program = program; }
        Shader stage(String stage) { return shaders.values().stream().filter(s -> s.stage.equals(stage)).findFirst().orElse(null); }
        boolean nativeTerrain() { Shader v = stage("VERTEX"); return v != null && ProbeSourceChecks.nativeTerrainVertex(v.source); }
    }

    private static final class Shader {
        final int shader;
        final String stage, sha256;
        final transient String source;
        final boolean driverSourceMatches;
        boolean compileObserved;
        int compileStatus;
        String compileLog, file;
        Shader(int shader, String stage, String source, boolean driverSourceMatches) {
            this.shader = shader; this.stage = stage; this.source = source; this.driverSourceMatches = driverSourceMatches;
            try { this.sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8))); }
            catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
        }
    }

    private static final class Uniform {
        int location;
        float[] actual, expected;
        boolean matches() {
            if (location < 0) return false;
            for (int i = 0; i < 4; i++) if (!Float.isFinite(actual[i]) || Math.abs(actual[i] - expected[i]) > 0.0001f) return false;
            return true;
        }
    }

    private static final class Bind {
        String phase;
        int currentProgram, samplerLocation = -1, samplerUnit = -1, texture, buffer, expectedBuffer, texels, internalFormat;
        boolean currentMatches, linkStillValid, scaleMode3;
        final Map<String, Uniform> uniforms = new LinkedHashMap<>();
        boolean valid() {
            return currentMatches && linkStillValid && scaleMode3 && uniforms.size() == 5
                    && uniforms.get("PhazeBlockColor").matches() && uniforms.get("PhazeBlockParams").matches()
                    && uniforms.get("u_PhazeChunkAnimParams").matches()
                    && uniforms.values().stream().filter(u -> u.location >= 0).allMatch(Uniform::matches)
                    && samplerLocation >= 0 && samplerUnit >= 0 && texture > 0 && texels > 0
                    && internalFormat == GL30.GL_R32F && expectedBuffer > 0 && buffer == expectedBuffer;
        }
    }
}
