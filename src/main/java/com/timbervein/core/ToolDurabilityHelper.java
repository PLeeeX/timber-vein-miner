package com.timbervein.core;

import com.timbervein.config.TimberVeinConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Server-side tool eligibility and durability helper (respecting vanilla Unbreaking via ItemStack.hurtAndBreak).
 */
public final class ToolDurabilityHelper {
	private ToolDurabilityHelper() {
	}

	public static boolean canFellLog(ServerPlayer player, ItemStack tool, TimberVeinConfig config) {
		if (player == null || config == null) {
			return false;
		}
		if (!config.timberRequireAxe) {
			return true;
		}
		return tool != null && !tool.isEmpty() && tool.is(ItemTags.AXES);
	}

	public static boolean canMineOre(ServerPlayer player, BlockState oreState, ItemStack tool, TimberVeinConfig config) {
		if (player == null || oreState == null || config == null) {
			return false;
		}
		if (!config.veinRequireCorrectTool) {
			return true;
		}
		if (tool == null || tool.isEmpty()) {
			return false;
		}
		// Require a pickaxe or proper tool that can actually harvest the ore's tier (e.g. iron+ for diamond, diamond+ for ancient debris)
		if (oreState.requiresCorrectToolForDrops()) {
			return player.hasCorrectToolForDrops(oreState);
		}
		return tool.is(ItemTags.PICKAXES) || player.hasCorrectToolForDrops(oreState);
	}

	/**
	 * Checks whether the current tool can still be used to break another chained block.
	 */
	public static boolean hasDurabilityForNextBlock(
		ServerPlayer player,
		ItemStack tool,
		boolean requireTool,
		TimberVeinConfig config
	) {
		if (player.isCreative()) {
			return true;
		}
		if (tool == null || tool.isEmpty()) {
			return !requireTool;
		}
		if (!config.damageToolPerBlock || !tool.isDamageableItem()) {
			return true;
		}
		int remaining = tool.getMaxDamage() - tool.getDamageValue();
		if (config.preventToolBreak) {
			return remaining > 1;
		}
		return remaining > 0;
	}

	/**
	 * Applies 1 point of mining durability damage to the player's main-hand tool using vanilla Unbreaking logic.
	 */
	public static void damageToolOnce(ServerLevel level, ServerPlayer player, ItemStack tool, TimberVeinConfig config) {
		if (player.isCreative() || !config.damageToolPerBlock || tool == null || tool.isEmpty() || !tool.isDamageableItem()) {
			return;
		}
		tool.hurtAndBreak(1, player, EquipmentSlot.MAINHAND);
	}
}
