package vorga.phazeclient.implement.update;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.UUID;

/** A detached installer that starts only after its client process exits. */
final class UpdateInstaller {
    private UpdateInstaller() { }

    static Process start(Path staged, Path target, long parentPid) throws IOException {
        Path directory = staged.toAbsolutePath().getParent();
        if (directory == null || target == null || parentPid <= 0) throw new IOException("Invalid update installation paths");
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path script = directory.resolve("install-update-" + UUID.randomUUID() + (windows ? ".ps1" : ".sh"));
        Path backup = target.resolveSibling(target.getFileName() + "." + UUID.randomUUID() + ".phaze-backup");
        String scriptText;
        ProcessBuilder builder;
        if (windows) {
            scriptText = "$ErrorActionPreference = 'Stop'\n"
                    + "$gamePid = " + parentPid + "\n"
                    + "while (Get-Process -Id $gamePid -ErrorAction SilentlyContinue) { Start-Sleep -Milliseconds 500 }\n"
                    + "$staged = '" + powershellLiteral(staged) + "'\n$target = '" + powershellLiteral(target)
                    + "'\n$backup = '" + powershellLiteral(backup) + "'\n"
                    + "if (-not (Test-Path -LiteralPath $staged -PathType Leaf)) { exit 2 }\n"
                    + "$moved = $false\n"
                    + "try { if (Test-Path -LiteralPath $target) { Move-Item -LiteralPath $target -Destination $backup; $moved = $true }\n"
                    + "  Move-Item -LiteralPath $staged -Destination $target\n"
                    + "} catch { if ($moved) { Move-Item -LiteralPath $backup -Destination $target -Force }; exit 3 }\n"
                    + "try { if ($moved) { Remove-Item -LiteralPath $backup -Force }; Remove-Item -LiteralPath $PSCommandPath -Force; Remove-Item -LiteralPath $PSScriptRoot -ErrorAction SilentlyContinue } catch {}\n";
            Files.writeString(script, "\uFEFF" + scriptText, StandardCharsets.UTF_8);
            builder = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-File", script.toString());
        } else {
            scriptText = "#!/bin/sh\nwhile kill -0 " + parentPid + " 2>/dev/null; do sleep 0.5; done\n"
                    + "staged='" + shellLiteral(staged) + "'\ntarget='" + shellLiteral(target)
                    + "'\nbackup='" + shellLiteral(backup) + "'\n"
                    + "[ -f \"$staged\" ] || exit 2\nmoved=0\n"
                    + "if [ -e \"$target\" ]; then mv -f -- \"$target\" \"$backup\" || exit 3; moved=1; fi\n"
                    + "if ! mv -f -- \"$staged\" \"$target\"; then [ \"$moved\" = 0 ] || mv -f -- \"$backup\" \"$target\"; exit 3; fi\n"
                    + "rm -f -- \"$backup\" \"$0\"\nrmdir -- '" + shellLiteral(directory) + "' 2>/dev/null || true\n";
            Files.writeString(script, scriptText, StandardCharsets.UTF_8);
            builder = new ProcessBuilder("/bin/sh", script.toString());
        }
        try {
            return builder.redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException error) {
            Files.deleteIfExists(script);
            throw error;
        }
    }

    private static String powershellLiteral(Path path) { return path.toAbsolutePath().toString().replace("'", "''"); }
    private static String shellLiteral(Path path) { return path.toAbsolutePath().toString().replace("'", "'\\''"); }

}
