package net.gripff.posloggermod;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;


public class EntityScanner {
    // Logger bound to the "PosLogger" category, matching the mod's logging namespace.
    private static final Logger LOGGER = LoggerFactory.getLogger("PosLogger");

    public static void scanAndLog() {
        // Grab the client's local player and current world (level).
        // Using `var` here relies on the fact that both are known Minecraft types
        // (LocalPlayer and ClientLevel); the compiler infers them from getInstance().
        var player = Minecraft.getInstance().player;
        var level = Minecraft.getInstance().level;

        // Defensive null-check: the player or level can be null when this runs
        // outside of an active gameplay session (e.g., during loading screens,
        // main menu, or after disconnect). Without this check, the calls below
        // would throw a NullPointerException.
        if (player == null || level == null) return;

        // Radius of 256 blocks = 16 chunks in each direction.
        // This defines a square (not circular) detection area around the player.
        double r = 256.0;

        // Build an axis-aligned bounding box (AABB) centered on the player
        // horizontally, spanning the full vertical range of a modern Minecraft
        // world: from Y = -64 (bottom of the deepslate layer in 1.18+) up to
        // Y = 319 (top build limit in 1.18+). This ensures entities at any
        // height within the world are captured, not just those near the
        // player's Y level.
        AABB area = new AABB(
                player.getX() - r, -64, player.getZ() - r,
                player.getX() + r, 319, player.getZ() + r
        );

        // Fetch all entities within the AABB. Passing `null` as the first
        // argument (the EntityType filter / predicate) means "no filtering" —
        // every entity type is returned, including items, mobs, projectiles,
        // etc. The returned list may be large given the huge 512x512 area.
        List<Entity> entities = level.getEntities(null, area);

        // Log the number of entities found. This is the only English-facing
        // output here; the original Russian log message has been translated.
        LOGGER.info("[PosLogger] scan found {} entities", entities.size());

        // Only bother writing to disk if there's actually something to log.
        // This avoids creating empty log entries / unnecessary file I/O.
        if (!entities.isEmpty()) {
            FileWriter.writeLog(entities);
        }
    }
}