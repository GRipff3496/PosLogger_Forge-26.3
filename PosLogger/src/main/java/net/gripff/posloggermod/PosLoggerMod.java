package net.gripff.posloggermod;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod(PosLoggerMod.MOD_ID)
// Registers this class as an automatic event subscriber on the client side only.
// Dist.CLIENT ensures the class is not loaded/active on a dedicated server,
// which is correct since the mod uses client-only APIs (Minecraft.getInstance()).
@Mod.EventBusSubscriber(modid = PosLoggerMod.MOD_ID, value = Dist.CLIENT)
public final class PosLoggerMod {
    public static final String MOD_ID = "posloggermod";

    // Tick counter used as a simple cooldown timer between scans.
    // Not thread-safe, but client tick events run on the client thread.
    private static int cooldown = 0;

    // Guards one-time settings loading. Set to true after the first tick,
    // regardless of whether load() succeeded — see notes below.
    private static boolean loaded = false;

    // SubscribeEvent on a static method inside an @EventBusSubscriber class
    // makes Forge invoke this every client tick, AFTER the tick's main logic
    // (TickEvent.ClientTickEvent.Post = end of tick).
    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent.Post event) {
        // Lazy initialization: load settings on the very first tick instead of
        // in the mod constructor. This avoids issues where the game directory
        // / config files aren't fully ready during early mod loading.
        if (!loaded) {
            ModSettings.load();
            loaded = true;
        }

        // If there's no player or no level, we're in a menu, loading screen,
        // or between worlds. Reset the cooldown so that when a world loads,
        // the first scan happens after a full interval rather than firing
        // immediately on whatever leftover counter value existed.
        if (Minecraft.getInstance().player == null || Minecraft.getInstance().level == null) {
            // When changing worlds, reset cooldown so we don't wait for the interval
            cooldown = 0;
            return;
        }

        // Count ticks and fire a scan once the configured interval is reached.
        cooldown++;
        if (cooldown < ModSettings.modIntervalTicks) return;
        cooldown = 0;

        // Perform the actual entity scan + log write.
        EntityScanner.scanAndLog();
    }
}