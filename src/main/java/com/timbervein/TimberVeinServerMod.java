package com.timbervein;

import com.timbervein.config.TimberVeinConfig;
import com.timbervein.config.TimberVeinConfigManager;
import net.fabricmc.api.DedicatedServerModInitializer;

/**
 * Dedicated server entrypoint.
 * Validates logical-server configuration state on dedicated server startup without referencing any client classes.
 */
public final class TimberVeinServerMod implements DedicatedServerModInitializer {
	@Override
	public void onInitializeServer() {
		TimberVeinConfig cfg = TimberVeinConfigManager.get();
		TimberVeinMod.LOGGER.info(
			"Timber & Vein Miner dedicated server ready (timber={}, maxLogs={}, leafTargetTicks={}, vein={}, maxOres={}, rawExcluded={}).",
			cfg.timberEnabled,
			cfg.timberMaxLogs,
			cfg.leafDecayTargetTicks,
			cfg.veinMinerEnabled,
			cfg.veinMaxOres,
			cfg.excludeRawOreBlocks
		);
	}
}
