package com.timbervein;

import com.timbervein.command.TimberVeinCommand;
import com.timbervein.config.TimberVeinConfigManager;
import com.timbervein.event.TimberVeinEvents;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common (main) entrypoint.
 * Registration order is strictly deterministic:
 * 1. Load & validate JSON config (compiles tag/block lookups)
 * 2. Register logical-server block break, tick, and lifecycle events
 * 3. Register admin/status Brigadier commands
 */
public final class TimberVeinMod implements ModInitializer {
	public static final String MOD_ID = "timbervein";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// 1. Config & compiled tag/block lookups first
		TimberVeinConfigManager.loadOrCreate();
		var cfg = TimberVeinConfigManager.get();

		// 2. Server-authoritative events (block break, leaf decay tick, lifecycle cleanup)
		TimberVeinEvents.register();

		// 3. Commands (depends on initialized config)
		TimberVeinCommand.register();

		LOGGER.info(
			"Timber & Vein Miner initialized (timber={} maxLogs={}, leafDecay={} targetTicks={}, vein={} maxOres={}, invertSneak={}).",
			cfg.timberEnabled,
			cfg.timberMaxLogs,
			cfg.leafDecayEnabled,
			cfg.leafDecayTargetTicks,
			cfg.veinMinerEnabled,
			cfg.veinMaxOres,
			cfg.invertSneak
		);
	}
}
