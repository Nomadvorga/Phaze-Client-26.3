package vorga.phazeclient.implement.update;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.jar.JarFile;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;

/** Opt-in network probe of the updater from the remapped release JAR; never schedules an install. */
public final class PublishedUpdateProbe {
    public static void main(String[] args) throws Exception {
        Path artifact = Path.of(System.getProperty("phaze.updateProbe.jar")).toAbsolutePath();
        String minecraft = "26.3", installedVersion = "1.1";
        String artifactVersion;
        try (JarFile jar = new JarFile(artifact.toFile()); var input = jar.getInputStream(jar.getJarEntry("fabric.mod.json"))) {
            artifactVersion = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject().get("version").getAsString();
        }
        Path sandbox = Files.createTempDirectory("phaze-published-update-");
        try (URLClassLoader loader = new URLClassLoader(new URL[]{artifact.toUri().toURL()}, PublishedUpdateProbe.class.getClassLoader()) {
            @Override protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (!name.startsWith("vorga.phazeclient.implement.update.")) return super.loadClass(name, resolve);
                synchronized (getClassLoadingLock(name)) {
                    Class<?> result = findLoadedClass(name);
                    if (result == null) result = findClass(name);
                    if (resolve) resolveClass(result);
                    return result;
                }
            }
        }) {
            Class<?> service = loader.loadClass("vorga.phazeclient.implement.update.UpdateService");
            Method modrinth = method(service, "findModrinth", String.class, String.class);
            Method github = method(service, "findGitHub", String.class, String.class);
            Object mr = modrinth.invoke(null, minecraft, installedVersion);
            Object gh = github.invoke(null, minecraft, installedVersion);
            Object currentMr = modrinth.invoke(null, minecraft, artifactVersion);
            Object currentGh = github.invoke(null, minecraft, artifactVersion);
            System.out.println("Current packaged client " + artifactVersion + ": Modrinth=" + currentMr + ", GitHub=" + currentGh);
            System.out.println("Published Modrinth candidate: " + mr);
            System.out.println("Published GitHub candidate: " + gh);
            Object candidate = mr != null ? mr : gh;
            if (candidate == null) throw new AssertionError("No published update is available to exercise the download path");
            Class<?> candidateType = candidate.getClass();
            if (!minecraft.equals(candidateType.getMethod("minecraftVersion").invoke(candidate))) {
                throw new AssertionError("Wrong Minecraft release selected: " + candidate);
            }
            String selectedVersion = (String) candidateType.getMethod("version").invoke(candidate);
            if (modrinth.invoke(null, minecraft, selectedVersion) != null) throw new AssertionError("Installed Modrinth release offered again");
            if (github.invoke(null, minecraft, "999.0") != null) throw new AssertionError("GitHub offered a downgrade");
            if (modrinth.invoke(null, "1.20.1", installedVersion) != null || github.invoke(null, "1.20.1", installedVersion) != null) {
                throw new AssertionError("An unsupported Minecraft release was selected");
            }
            Path target = Files.copy(artifact, sandbox.resolve("installed-client.jar"));
            byte[] before = Files.readAllBytes(target);
            Class<?> factoryType = loader.loadClass("vorga.phazeclient.implement.update.UpdateService$ConnectionFactory");
            Method open = method(service, "open", String.class);
            Object factory = Proxy.newProxyInstance(loader, new Class<?>[]{factoryType}, (proxy, method, params) -> {
                try { return open.invoke(null, params[0]); }
                catch (InvocationTargetException error) { throw error.getCause(); }
            });
            Path downloaded = (Path) method(service, "stage", candidateType, Path.class, factoryType)
                    .invoke(null, candidate, target, factory);
            if (!java.util.Arrays.equals(before, Files.readAllBytes(target))) throw new AssertionError("Staging modified installed mod");
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(downloaded)));
            System.out.println("Packaged updater live probe passed: Minecraft " + minecraft + ", installed " + installedVersion
                    + ", selected " + selectedVersion + ", " + Files.size(downloaded) + " bytes, SHA-256=" + hash);
            System.out.println("Real HTTPS download, SHA-512, Fabric metadata and isolated staging verified; no installer launched.");
            System.out.println("Historical nonmonotonic release labels are covered by verifyUpdates.");
        } finally {
            try (var paths = Files.walk(sandbox)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    private static Method method(Class<?> type, String name, Class<?>... parameters) throws Exception {
        Method method = type.getDeclaredMethod(name, parameters);
        method.setAccessible(true);
        return method;
    }
}
