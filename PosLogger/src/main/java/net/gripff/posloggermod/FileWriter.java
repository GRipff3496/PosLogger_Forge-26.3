package net.gripff.posloggermod;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class FileWriter {
    // Logger bound to the "PosLogger" category, matching the mod's logging namespace.
    private static final Logger LOGGER = LoggerFactory.getLogger("PosLogger");

    public static void writeLog(List<Entity> entities) {
        // Nothing to write -> bail out immediately. Guards against creating
        // empty files and wasting disk I/O.
        if (entities.isEmpty()) return;

        // The output directory comes from the mod settings (settings.json).
        // If it's unset or blank, we can't write anywhere useful, so warn and skip.
        // This is a silent-config-mistake guard: the user may have forgotten to
        // configure mod_logs_path.
        if (ModSettings.modLogsPath == null || ModSettings.modLogsPath.isBlank()) {
            LOGGER.warn("[PosLogger] mod_logs_path is not set in settings.json, log skipped.");
            return;
        }

        Path outputDir = Paths.get(ModSettings.modLogsPath);

        // Build a timestamped filename so each scan produces a distinct file
        // (e.g. poslogger_11-12-2026_14-30-05.txt). This avoids overwriting
        // previous logs and makes files chronologically sortable.
        LocalDateTime now = LocalDateTime.now();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yyyy_HH-mm-ss");
        String fileName = "poslogger_" + now.format(formatter) + ".txt";
        Path fullPath = outputDir.resolve(fileName);
        Path tmpPath = outputDir.resolve(fileName + ".tmp");

        // Serialize each entity into a single text line:
        //   [PosLogger] <registry id> <display name> <x> <y> <z>
        // Coordinates are formatted with 2 decimal places (%.2f).
        List<String> lines = new ArrayList<>();
        for (Entity e : entities) {
            // Registry key of the entity type, e.g. "minecraft:zombie".
            String type = EntityType.getKey(e.getType()).toString();
            // Display name with spaces replaced by underscores, so the
            // space-delimited line format stays parseable.
            String name = e.getDisplayName().getString().replace(' ', '_');
            // Fallback: if the display name is empty (unnamed entity with no
            // default name?), use the registry type instead of an empty field.
            if (name.isEmpty()) name = type;
            lines.add(String.format("[PosLogger] %s %s %.2f %.2f %.2f",
                    type, name, e.getX(), e.getY(), e.getZ()));
        }

        try {
            // Ensure the target directory exists (creates parents as needed).
            Files.createDirectories(outputDir);

            // Atomic write: write to a temporary file first, then rename it
            // into place. This guarantees that readers never see a partially
            // written log — either the old file stays or the complete new one
            // appears.
            Files.write(tmpPath, lines);
            try {
                Files.move(tmpPath, fullPath, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFailed) {
                // Some filesystems do not support ATOMIC_MOVE — fall back to a
                // regular move. The write is no longer strictly atomic, but
                // it still works correctly.
                Files.move(tmpPath, fullPath, StandardCopyOption.REPLACE_EXISTING);
            }
            LOGGER.info("[PosLogger] Wrote {} entities to {}", lines.size(), fullPath.toAbsolutePath());
        } catch (IOException e) {
            LOGGER.error("[PosLogger] Failed to write to {}", fullPath.toAbsolutePath(), e);
            // Clean up the leftover temp file so we don't accumulate garbage
            // on repeated failures. Failures to delete are intentionally ignored.
            try { Files.deleteIfExists(tmpPath); } catch (IOException ignored) {}
        }
    }
}