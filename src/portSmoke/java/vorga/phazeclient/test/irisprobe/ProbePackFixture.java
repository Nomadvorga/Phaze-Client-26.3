package vorga.phazeclient.test.irisprobe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Installs only the four original test resources, without replacing an existing pack or touching config. */
final class ProbePackFixture {
    private static final String PACK = "Phaze-Iris-Native-Probe";
    private static final List<String> FILES = List.of("gbuffers_terrain.vsh", "gbuffers_terrain.fsh", "final.vsh", "final.fsh");
    private static final String RESOURCE_ROOT = "/fixtures/iris-active/" + PACK + "/shaders/";

    private ProbePackFixture() {}

    static void install(Path sandbox, Path packs) {
        ProbeSourceChecks.require(Boolean.getBoolean("phaze.port.irisActiveProbe"), "Fixture installation requires explicit active-pack probe opt-in");
        Path root = sandbox.toAbsolutePath().normalize();
        ProbeSourceChecks.require(root.equals(sandbox) && root.endsWith(Path.of("build", "port-smoke-client")), "Fixture requires the exact portSmoke sandbox");
        ProbeSourceChecks.require(packs.equals(root.resolve("shaderpacks")), "Fixture shaderpacks path escaped portSmoke sandbox");
        Path pack = packs.resolve(PACK), shaders = pack.resolve("shaders");
        try {
            requireCanonical(root);
            for (Path path : List.of(packs, pack, shaders)) if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) requireCanonical(path);
            Map<Path, byte[]> expected = new LinkedHashMap<>();
            // Read and validate every source/destination before creating any fixture files.
            for (String file : FILES) {
                byte[] bytes;
                try (var input = ProbePackFixture.class.getResourceAsStream(RESOURCE_ROOT + file)) {
                    ProbeSourceChecks.require(input != null, "Missing tracked original Iris fixture resource " + file);
                    bytes = input.readAllBytes();
                }
                Path destination = shaders.resolve(file);
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                    requireCanonical(destination);
                    ProbeSourceChecks.require(Files.isRegularFile(destination) && Arrays.equals(bytes, Files.readAllBytes(destination)), "Refusing to replace differing existing sandbox fixture " + destination);
                }
                expected.put(destination, bytes);
            }
            if (Files.exists(pack)) {
                Set<Path> allowed = Set.of(pack, shaders, shaders.resolve(FILES.get(0)), shaders.resolve(FILES.get(1)), shaders.resolve(FILES.get(2)), shaders.resolve(FILES.get(3)));
                try (var existing = Files.walk(pack)) {
                    existing.forEach(path -> ProbeSourceChecks.require(allowed.contains(path), "Unexpected existing pack content; refusing fixture installation: " + path));
                }
            }
            Files.createDirectories(shaders);
            for (Path path : List.of(packs, pack, shaders)) requireCanonical(path);
            for (var entry : expected.entrySet()) {
                if (!Files.exists(entry.getKey(), LinkOption.NOFOLLOW_LINKS)) Files.write(entry.getKey(), entry.getValue(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
        } catch (IOException failure) {
            throw new AssertionError("Cannot install original Iris fixture inside guarded sandbox", failure);
        }
    }

    private static void requireCanonical(Path path) throws IOException {
        ProbeSourceChecks.require(!Files.isSymbolicLink(path) && path.toRealPath().equals(path.toAbsolutePath().normalize()), "Fixture path aliases another location: " + path);
    }
}
