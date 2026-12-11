package net.gripff.posloggermod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class ModSettings {
    // Logger bound to the "PosLogger" category, matching the mod's logging namespace.
    private static final Logger LOGGER = LoggerFactory.getLogger("PosLogger");

    // Output directory for logs. Populated by load() from settings.json.
    // Deliberately left without a default: if the config is missing this,
    // writeLog() will detect the null and skip writing.
    public static String modLogsPath;

    // Scan interval in ticks. Default 2400 ticks = 120 seconds = 2 minutes
    // (20 ticks per second in Minecraft). Settable via settings.json.
    public static int modIntervalTicks = 2400;

    /**
     * @return true if the settings were loaded successfully.
     */
    public static boolean load() {
        // Locate settings.json by trying several candidate locations.
        Path settingsPath = resolveSettingsPath();
        if (settingsPath == null) {
            LOGGER.error("[PosLogger] settings.json not found, using defaults");
            return false;
        }
        try {
            // Read the whole file and parse it as JSON. Any malformed JSON or
            // I/O failure is caught below and reported without crashing the mod.
            String json = Files.readString(settingsPath);
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();

            // Expected schema: { "variables": { "mod_logs_path": "...",
            //                                  "mod_interval_ticks": 2400 } }
            // The 'variables' wrapper is mandatory; without it we can't proceed.
            if (!root.has("variables")) {
                LOGGER.error("[PosLogger] settings.json has no 'variables': {}", settingsPath);
                return false;
            }
            JsonObject vars = root.getAsJsonObject("variables");

            // mod_logs_path is required — without an output directory there is
            // nowhere to write logs, so fail loudly rather than silently skip.
            if (!vars.has("mod_logs_path")) {
                LOGGER.error("[PosLogger] settings.json has no 'mod_logs_path'");
                return false;
            }
            modLogsPath = vars.get("mod_logs_path").getAsString();

            // mod_interval_ticks is optional. If present, clamp it to a minimum
            // of 20 ticks (1 second) to prevent absurdly frequent scans that
            // would hammer the client. The default (2400) is kept otherwise.
            if (vars.has("mod_interval_ticks")) {
                modIntervalTicks = Math.max(20, vars.get("mod_interval_ticks").getAsInt());
            }

            LOGGER.info("[PosLogger] settings.json: path={}, interval={} ticks",
                    modLogsPath, modIntervalTicks);
            return true;
        } catch (IOException | RuntimeException e) {
            // RuntimeException covers Gson failures (malformed JSON, wrong
            // types, missing fields accessed via getAsJsonObject, etc.).
            // IOException covers file read errors. Both are non-fatal: the mod
            // keeps running with defaults.
            LOGGER.error("[PosLogger] Error reading settings.json: {}", settingsPath, e);
            return false;
        }
    }

    private static Path resolveSettingsPath() {
        // Priority 1: explicit override via JVM system property, e.g.
        //   -Dposlogger.settings=/path/to/settings.json
        // Useful for testing or non-standard installs.
        String prop = System.getProperty("poslogger.settings");
        if (prop != null) {
            Path p = Paths.get(prop);
            if (Files.exists(p)) return p;
        }

        // Priority 2: conventional mod config location relative to the game dir.
        Path p = Paths.get("config", "poslogger", "settings.json");
        if (Files.exists(p)) return p;

        // Priority 3: fallback — settings.json in the working directory.
        p = Paths.get("settings.json");
        if (Files.exists(p)) return p;

        // Nothing found anywhere.
        return null;
    }
}