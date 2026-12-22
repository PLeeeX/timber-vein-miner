package com.timbervein.core;

import com.timbervein.config.TimberVeinConfig;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-authoritative Ore Vein Miner service.
 * Rules:
 * - Chains ONLY adjacent blocks of the exact same block type (different ore types are excluded).
 * - Excludes raw ore storage blocks (raw_*_block, etc.) and configured exclusions.
 * - No hand-placed tracking (removed by design).
 * - Requires sneak (respecting config invertSneak) + proper tool.
 * - Ore drops follow 100% vanilla drop behavior (NO XZ lock).
 */
public final class VeinMinerService {
	private VeinMinerService() {
	}

	public static boolean shouldAttemptVeinMine(
		ServerLevel level,
		ServerPlayer player,
		BlockPos originPos,
		BlockState originState,
		TimberVeinConfig config
	) {
		if (level == null || player == null || originPos == null || originState == null || config == null) {
			return false;
		}
		if (!config.veinMinerEnabled || player.isSpectator()) {
			return false;
		}
		if (!config.isSneakConditionMet(player)) {
			return false;
		}
		if (!config.isTargetOre(originState)) {
			return false;
		}
		ItemStack tool = player.getMainHandItem();
		return ToolDurabilityHelper.canMineOre(player, originState, tool, config);
	}

	public static boolean tryMineConnectedVeinAfterOriginBreak(
		ServerLevel level,
		ServerPlayer player,
		BlockPos originPos,
		BlockState originState,
		TimberVeinConfig config
	) {
		if (!shouldAttemptVeinMine(level, player, originPos, originState, config)) {
			return false;
		}

		Block originOreBlock = originState.getBlock();
		List<BlockPos> veinBlocks = collectSameTypeOreVein(level, originPos, originOreBlock, config);
		if (veinBlocks.isEmpty()) {
			return true;
		}

		ItemStack tool = player.getMainHandItem();
		boolean isCreative = player.isCreative();
		ItemStack toolCopy = isCreative ? ItemStack.EMPTY : tool.copy();

		int totalCandidates = veinBlocks.size();
		int particleLimit = config.maxBreakParticlesPerChain;
		int particleStep = (particleLimit <= 0 || totalCandidates <= 0)
			? Integer.MAX_VALUE
			: Math.max(1, (totalCandidates + particleLimit - 1) / particleLimit);
		int particlesEmitted = 0;
		int brokenCount = 0;

		for (int i = 0; i < totalCandidates; i++) {
			if (!ToolDurabilityHelper.hasDurabilityForNextBlock(player, tool, config.veinRequireCorrectTool, config)) {
				break;
			}
			BlockPos orePos = veinBlocks.get(i);
			if (!level.isLoaded(orePos)) {
				continue;
			}
			BlockState currentState = level.getBlockState(orePos);
			// Strict same-block-type guard (singleton identity avoids 26.x TypedInstance erasure differences)
			if (currentState.getBlock() != originOreBlock) {
				continue;
			}
			// Re-verify tool validity in case item broke or changed
			if (!ToolDurabilityHelper.canMineOre(player, currentState, tool, config)) {
				break;
			}

			boolean emitParticles = particleLimit > 0
				&& particlesEmitted < particleLimit
				&& (brokenCount % particleStep == 0);
			if (breakSingleOre(level, player, orePos, currentState, tool, toolCopy, isCreative, emitParticles, config)) {
				if (emitParticles) {
					particlesEmitted++;
				}
				brokenCount++;
			}
		}

		if (!isCreative && brokenCount > 0) {
			player.awardStat(Stats.BLOCK_MINED.get(originOreBlock), brokenCount);
			player.causeFoodExhaustion(0.005F * brokenCount);
		}
		return true;
	}

	private static boolean breakSingleOre(
		ServerLevel level,
		ServerPlayer player,
		BlockPos pos,
		BlockState state,
		ItemStack tool,
		ItemStack toolCopy,
		boolean isCreative,
		boolean emitParticles,
		TimberVeinConfig config
	) {
		BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;

		if (emitParticles) {
			level.levelEvent(2001, pos, Block.getId(state));
		}
		boolean removed = level.removeBlock(pos, false);
		if (!removed) {
			return false;
		}

		if (!isCreative) {
			// Intentionally NO LogDropContext lock: ore drops stay 100% vanilla.
			// Block.dropResources internally invokes state.spawnAfterBreak (XP orbs & break side-effects)
			// using the running Minecraft version's exact signature across all 26.x releases.
			Block.dropResources(state, level, pos, blockEntity, player, toolCopy);
			ToolDurabilityHelper.damageToolOnce(level, player, tool, config);
		}
		return true;
	}

	/**
	 * Zero-allocation 26-connected BFS collecting adjacent blocks of the exact same ore block type.
	 */
	private static List<BlockPos> collectSameTypeOreVein(
		ServerLevel level,
		BlockPos originPos,
		Block targetOreBlock,
		TimberVeinConfig config
	) {
		int maxAdditional = Math.max(0, config.veinMaxOres - 1);
		if (maxAdditional <= 0) {
			return List.of();
		}

		LongArrayFIFOQueue queue = new LongArrayFIFOQueue(32);
		LongOpenHashSet visited = new LongOpenHashSet(64);
		List<BlockPos> found = new ArrayList<>(Math.min(maxAdditional, 32));
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		long originKey = originPos.asLong();
		visited.add(originKey);
		queue.enqueue(originKey);

		while (!queue.isEmpty() && found.size() < maxAdditional) {
			long current = queue.dequeueLong();
			int cx = BlockPos.getX(current);
			int cy = BlockPos.getY(current);
			int cz = BlockPos.getZ(current);

			for (int dx = -1; dx <= 1; dx++) {
				int nx = cx + dx;
				for (int dy = -1; dy <= 1; dy++) {
					int ny = cy + dy;
					for (int dz = -1; dz <= 1; dz++) {
						if (dx == 0 && dy == 0 && dz == 0) {
							continue;
						}
						int nz = cz + dz;
						long key = BlockPos.asLong(nx, ny, nz);
						if (!visited.add(key)) {
							continue;
						}
						cursor.set(nx, ny, nz);
						if (!level.isLoaded(cursor)) {
							continue;
						}
						BlockState nextState = level.getBlockState(cursor);
						// Strict same-block-type check (excludes other ore variants and any non-matching blocks)
						if (nextState.getBlock() == targetOreBlock) {
							found.add(cursor.immutable());
							queue.enqueue(key);
							if (found.size() >= maxAdditional) {
								return found;
							}
						}
					}
				}
			}
		}

		return found;
	}
}
