package com.timbervein.command;

import com.mojang.brigadier.CommandDispatcher;
import com.timbervein.TimberVeinMod;
import com.timbervein.config.TimberVeinConfig;
import com.timbervein.config.TimberVeinConfigManager;
import com.timbervein.core.LeafDecayScheduler;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.server.permissions.Permissions;

import java.util.Locale;

/**
 * Registers the /timbervein admin/status command with proper Minecraft 26+ permission checks.
 * - /timbervein (or /timbervein status): Displays live config & scheduler status (requires gamemaster permission).
 * - /timbervein reload: Reloads and re-validates timbervein.json from disk (requires gamemaster permission).
 */
public final class TimberVeinCommand {
	private TimberVeinCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register(TimberVeinCommand::registerCommands);
	}

	public static boolean hasOperatorPermission(CommandSourceStack source) {
		return source != null && hasOperatorPermission(source.permissions());
	}

	public static boolean hasOperatorPermission(PermissionSet permissions) {
		return permissions != null && permissions.hasPermission(Permissions.COMMANDS_GAMEMASTER);
	}

	public static void registerCommands(
		CommandDispatcher<CommandSourceStack> dispatcher,
		CommandBuildContext registryAccess,
		Commands.CommandSelection environment
	) {
		if (dispatcher == null) {
			return;
		}
		dispatcher.register(
			Commands.literal("timbervein")
				.requires(Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER)))
				.executes(ctx -> executeStatus(ctx.getSource()))
				.then(Commands.literal("status")
					.executes(ctx -> executeStatus(ctx.getSource())))
				.then(Commands.literal("reload")
					.executes(ctx -> executeReload(ctx.getSource())))
		);
		TimberVeinMod.LOGGER.info(
			"Registered OP-only /timbervein commands (status, reload; environment={}).",
			environment
		);
	}

	private static int executeStatus(CommandSourceStack source) {
		TimberVeinConfig cfg = TimberVeinConfigManager.get();

		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.timbervein.header",
			"=== Timber & Vein Miner Config Status ==="
		), false);
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.timbervein.timber",
			"Timber: %s (Max Logs: %s, Require Axe: %s, XZ Drop Lock: %s)",
			flagText(cfg.timberEnabled),
			cfg.timberMaxLogs,
			flagText(cfg.timberRequireAxe),
			flagText(cfg.timberLockDropsXZ)
		), false);

		String secondsFormatted = String.format(Locale.ROOT, "%.2f", cfg.leafDecayTargetTicks / 20.0D);
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.timbervein.leaf_decay",
			"Leaf Decay: %s (Target: %s ticks / %ss, Per-Tree/Tick Cap: %s, Global/Tick Cap: %s, Active Tasks: %s)",
			flagText(cfg.leafDecayEnabled),
			cfg.leafDecayTargetTicks,
			secondsFormatted,
			cfg.leafDecayMaxPerTick,
			cfg.leafDecayGlobalTickBudget,
			LeafDecayScheduler.getActiveTaskCount()
		), false);

		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.timbervein.vein",
			"Vein Miner: %s (Max Ores: %s, Require Proper Tool: %s, Same-Block Only: true, Raw Blocks Excluded: %s)",
			flagText(cfg.veinMinerEnabled),
			cfg.veinMaxOres,
			flagText(cfg.veinRequireCorrectTool),
			flagText(cfg.excludeRawOreBlocks)
		), false);

		Component sneakMode = cfg.invertSneak
			? Component.translatableWithFallback("command.timbervein.sneak_inverted", "Active normally (Sneak to suppress)")
			: Component.translatableWithFallback("command.timbervein.sneak_normal", "Sneak to activate");
		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.timbervein.sneak",
			"Sneak Activation: %s (Invert Sneak: %s)",
			sneakMode,
			flagText(cfg.invertSneak)
		), false);

		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.timbervein.durability",
			"Tool Durability: Per-Block Damage=%s, Prevent Tool Break=%s",
			flagText(cfg.damageToolPerBlock),
			flagText(cfg.preventToolBreak)
		), false);

		source.sendSuccess(() -> Component.translatableWithFallback(
			"command.timbervein.ore_targets",
			"Ore Targets: %s tags, %s explicit blocks, %s excluded blocks",
			cfg.getCompiledOreTags().size(),
			cfg.getCompiledOreBlocks().size(),
			cfg.getCompiledExcludedOreBlocks().size()
		), false);

		return 1;
	}

	private static int executeReload(CommandSourceStack source) {
		boolean ok = TimberVeinConfigManager.reload();
		if (ok) {
			source.sendSuccess(
				() -> Component.translatableWithFallback(
					"command.timbervein.reloaded",
					"Timber & Vein Miner configuration reloaded from %s.",
					TimberVeinConfigManager.getConfigPath().toString()
				),
				true
			);
			return 1;
		}
		source.sendFailure(Component.translatableWithFallback(
			"command.timbervein.reload_failed",
			"Failed to reload configuration; keeping validated fallback values."
		));
		return 0;
	}

	private static Component flagText(boolean value) {
		return value
			? Component.translatableWithFallback("command.timbervein.enabled", "ON")
			: Component.translatableWithFallback("command.timbervein.disabled", "OFF");
	}
}
