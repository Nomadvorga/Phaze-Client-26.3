package vorga.phazeclient.implement.update;

import java.nio.file.Files;
import java.nio.file.Path;

/** Checks persisted notice choices across restarts and installed client versions. */
public final class UpdatePreferencesChecks {
    public static void main(String[] args) throws Exception {
        Path directory = Files.createTempDirectory("phaze-update-preferences-");
        Path file = directory.resolve("updates.json");
        try {
            UpdatePreferences preferences = new UpdatePreferences(file, "1.3");
            check(!preferences.isIgnored("1.12"), "fresh installations show available updates");
            preferences.ignore("1.12");
            check(preferences.isIgnored("1.12"), "the selected release is suppressed");
            UpdatePreferences restarted = new UpdatePreferences(file, "1.3");
            check(restarted.isIgnored("1.12"), "suppression survives a restart");
            check(restarted.isIgnored("1.13"), "suppression lasts until installing a different client version");
            check(!new UpdatePreferences(file, "1.12").isIgnored("1.13"), "a client upgrade restores notices");
            check(!new UpdatePreferences(file, "1.12").isIgnored("1.13"), "restored notices survive restart");
            check(!new UpdatePreferences(file, "1.3").isIgnored("1.13"), "downgrading cannot resurrect old suppression");
            Files.writeString(file, "{\"ignoredVersion\":\"1.12\"}");
            check(new UpdatePreferences(file, "1.3").isIgnored("1.12"), "legacy preferences migrate");
            check(new UpdatePreferences(file, "1.3").isIgnored("1.13"), "migration persists for installed version");
            check(!new UpdatePreferences(file, "1.12").isIgnored("1.13"), "migration expires after upgrade");
            Files.writeString(file, "{\"ignoredVersion\":\"1.12\"}");
            check(!new UpdatePreferences(file, "1.12").isIgnored("1.13"), "installed legacy release does not suppress notices");
            Files.writeString(file, "invalid json");
            check(!new UpdatePreferences(file, "1.3").isIgnored("1.12"), "corrupt preferences do not hide updates");
            UpdatePreferences repaired = new UpdatePreferences(file, "1.3");
            repaired.ignore("1.12");
            check(new UpdatePreferences(file, "1.3").isIgnored("1.12"), "corrupt preferences can be replaced");
        } finally {
            Files.deleteIfExists(file.resolveSibling("updates.json.tmp"));
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        }
        System.out.println("Update preferences checks passed: 13 (restart, upgrade, migration and corrupt-file recovery)");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
