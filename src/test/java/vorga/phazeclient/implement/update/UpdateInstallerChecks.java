package vorga.phazeclient.implement.update;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Runs the actual OS installer in a sandbox with spaces, Unicode and quotes in its paths. */
public final class UpdateInstallerChecks {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("phaze updater тест '");
        Process game = null, installer = null;
        int checks = 0;
        try {
            Path mods = Files.createDirectories(directory.resolve("mods"));
            Path staging = Files.createDirectories(mods.resolve(".phaze-update"));
            Path target = UpdateServiceChecks.jar(mods.resolve("Phaze Client ' v1.3.jar"), "phaze", "1.3", "26.3");
            Path staged = UpdateServiceChecks.jar(staging.resolve("update ' новая.jar"), "phaze", "1.12", "26.3");
            byte[] oldBytes = Files.readAllBytes(target), newBytes = Files.readAllBytes(staged);
            String executable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win") ? "java.exe" : "java";
            game = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                    "-cp", Path.of(WaitingGame.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString(), WaitingGame.class.getName())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            installer = UpdateService.startInstaller(staged, target, game.pid());
            check(!installer.waitFor(2, TimeUnit.SECONDS), "installer waits while the client process is alive"); checks++;
            check(Arrays.equals(Files.readAllBytes(target), oldBytes) && Files.exists(staged), "running game's JAR stays untouched"); checks++;
            game.destroy();
            check(game.waitFor(10, TimeUnit.SECONDS), "sandbox game process exits"); checks++;
            check(installer.waitFor(20, TimeUnit.SECONDS) && installer.exitValue() == 0, "installer completes after client exit"); checks++;
            check(Arrays.equals(Files.readAllBytes(target), newBytes), "new version replaces the same mod file"); checks++;
            check(!Files.exists(staged), "staged JAR is consumed"); checks++;
            try (var paths = Files.walk(mods)) {
                check(paths.noneMatch(path -> path.toString().endsWith(".phaze-backup") || path.toString().endsWith(".ps1")
                        || path.toString().endsWith(".sh")), "successful install removes its backup and helper"); checks++;
            }
            if (executable.equals("java.exe")) {
                Files.createDirectories(staging);
                Path locked = UpdateServiceChecks.jar(staging.resolve("locked update.jar"), "phaze", "1.13", "26.3");
                String lockCode = "$handle = [IO.File]::Open('" + locked.toString().replace("'", "''")
                        + "', [IO.FileMode]::Open, [IO.FileAccess]::Read, [IO.FileShare]::Read); "
                        + "[Console]::WriteLine('ready'); [Console]::ReadLine() | Out-Null; $handle.Dispose()";
                String encoded = Base64.getEncoder().encodeToString(lockCode.getBytes(StandardCharsets.UTF_16LE));
                Process holder = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encoded).start();
                try {
                    String ready = CompletableFuture.supplyAsync(() -> {
                        try { return holder.inputReader().readLine(); }
                        catch (Exception error) { throw new RuntimeException(error); }
                    }).get(10, TimeUnit.SECONDS);
                    check("ready".equals(ready), "sandbox fixture locks the staged JAR"); checks++;
                    installer = UpdateService.startInstaller(locked, target, game.pid());
                    check(installer.waitFor(20, TimeUnit.SECONDS) && installer.exitValue() == 3, "failed replacement reports a helper failure"); checks++;
                    check(Arrays.equals(Files.readAllBytes(target), newBytes), "failed replacement restores the previous JAR from backup"); checks++;
                } finally {
                    holder.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
                }
            }
        } finally {
            if (game != null && game.isAlive()) game.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            if (installer != null && installer.isAlive()) installer.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            try (var paths = Files.walk(directory)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
        System.out.println("Update installer checks passed: " + checks + " (actual helper waits for process exit and replaces a sandboxed JAR)");
    }

    public static final class WaitingGame {
        public static void main(String[] args) throws Exception { System.in.read(); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
