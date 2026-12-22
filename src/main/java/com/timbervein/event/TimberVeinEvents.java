package com.timbervein.event;

import com.timbervein.config.TimberVeinConfig;
import com.timbervein.config.TimberVeinConfigManager;
import com.timbervein.core.LeafDecayScheduler;
import com.timbervein.core.LogDropContext;
import com.timbervein.core.TreeFellerService;
import com.timbervein.core.VeinMinerService;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers all Logical Server lifecycle, tick, datapack reload, and block-break events.
 * Strictly guards against re-entrancy, redundant checks, and stale ThreadLocal drop-lock state.
 */
public final class TimberVeinEvents {
	private static final ThreadLocal<Boolean> PROCESSING = ThreadLocal.withInitial(() -> Boolean.FALSE);

	private TimberVeinEvents() {
	}

	public static void register() {
		PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, blockEntity) -> {
			if (world.isClientSide() || Boolean.TRUE.equals(PROCESSING.get())) {
				return true;
			}
			if (!(world instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
				return true;
			}

			TimberVeinConfig config = TimberVeinConfigManager.get();
			if (config.timberLockDropsXZ
				&& TreeFellerService.shouldAttemptTimber(serverLevel, serverPlayer, pos, state, config)) {
				LogDropContext.markOriginLogBreak(pos);
			}
			return true;
		});

		PlayerBlockBreakEvents.CANCELED.register((world, player, pos, state, blockEntity) -> {
			if (!world.isClientSide()) {
				LogDropContext.clearOriginLogBreak();
			}
		});

		PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
			if (world.isClientSide()) {
				return;
			}
			// Always clear origin log drop lock immediately after vanilla playerDestroy completes
			LogDropContext.clearOriginLogBreak();

			if (Boolean.TRUE.equals(PROCESSING.get())) {
				return;
			}
			if (!(world instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
				return;
			}

			TimberVeinConfig config = TimberVeinConfigManager.get();
			PROCESSING.set(Boolean.TRUE);
			try {
				if (!TreeFellerService.tryFellTreeAfterOriginBreak(serverLevel, serverPlayer, pos, state, config)) {
					VeinMinerService.tryMineConnectedVeinAfterOriginBreak(serverLevel, serverPlayer, pos, state, config);
				}
			} finally {
				PROCESSING.remove();
				LogDropContext.clearOriginLogBreak();
			}
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			LogDropContext.resetSafety();
			LeafDecayScheduler.onServerTick(server);
		});

		ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resourceManager, success) -> {
			if (success) {
				TimberVeinConfigManager.get().clearRuntimeCaches();
			}
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			LeafDecayScheduler.clearAll();
			LogDropContext.resetSafety();
		});
	}
}
