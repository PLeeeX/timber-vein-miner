package com.timbervein.client;

import com.timbervein.TimberVeinMod;
import net.fabricmc.api.ClientModInitializer;

/**
 * Strictly isolated client entrypoint (in src/client source set).
 * All gameplay logic (timber, leaf decay, vein mining, drops, durability) is authoritative on the Logical Server.
 */
public final class TimberVeinClientMod implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		TimberVeinMod.LOGGER.info("Timber & Vein Miner client entrypoint initialized (server-authoritative mode).");
	}
}
