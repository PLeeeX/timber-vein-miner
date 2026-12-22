package com.timbervein.core;

import com.timbervein.config.TimberVeinConfig;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Server-authoritative Timber (Tree Felling) service.
 * Supports 1x1 normal trees, 2x2 giant trees (spruce, jungle, dark oak, pale oak),
 * and branching trees (large oak, acacia, cherry, mangrove, poplar) based on connected trunk cluster height.
 * Uses primitive fastutil BFS containers, mutable BlockPos cursors, and batched stat/exhaustion updates.
 */
public final class TreeFellerService {
	private static final int LEAF_SEARCH_RADIUS = LeavesBlock.DECAY_DISTANCE - 1; // 6 blocks (vanilla decay distance)
	private static final int MAX_CANDIDATE_LEAVES = 4096;
	private static final int[][] CARDINAL_DIRS = {
		{1, 0, 0}, {-1, 0, 0},
		{0, 1, 0}, {0, -1, 0},
		{0, 0, 1}, {0, 0, -1}
	};

	private TreeFellerService() {
	}

	/**
	 * Quick pre-check called in PlayerBlockBreakEvents.BEFORE so the origin log's drops can also be XZ-locked.
	 */
	public static boolean shouldAttemptTimber(
		ServerLevel level,
		ServerPlayer player,
		BlockPos originPos,
		BlockState originState,
		TimberVeinConfig config
	) {
		if (level == null || player == null || originPos == null || originState == null || config == null) {
			return false;
		}
		if (!config.timberEnabled || player.isSpectator()) {
			return false;
		}
		if (!originState.is(BlockTags.LOGS)) {
			return false;
		}
		if (!config.isSneakConditionMet(player)) {
			return false;
		}
		ItemStack tool = player.getMainHandItem();
		return ToolDurabilityHelper.canFellLog(player, tool, config);
	}

	/**
	 * Attempts to fell the connected trunk cluster after the player breaks {@code originPos}.
	 *
	 * @return true if the origin block matched Timber eligibility (avoiding redundant Vein Miner checks).
	 */
	public static boolean tryFellTreeAfterOriginBreak(
		ServerLevel level,
		ServerPlayer player,
		BlockPos originPos,
		BlockState originState,
		TimberVeinConfig config
	) {
		if (!shouldAttemptTimber(level, player, originPos, originState, config)) {
			return false;
		}

		Block originLogBlock = originState.getBlock();
		TrunkCluster cluster = collectConnectedTrunkCluster(level, originPos, originLogBlock, config);

		List<BlockPos> allTrunkLogs = new ArrayList<>(cluster.additionalLogs.size() + 1);
		BlockPos immutableOrigin = originPos.immutable();
		allTrunkLogs.add(immutableOrigin);
		allTrunkLogs.addAll(cluster.additionalLogs);

		// Collect associated non-persistent canopy leaves bounded by the connected trunk cluster's max height
		LongArrayList canopyLeaves = collectAssociatedLeaves(level, allTrunkLogs, cluster.minY, cluster.maxY);

		if (config.timberRequireLeaves && canopyLeaves.isEmpty()) {
			return true;
		}

		// Sort logs top-to-bottom so upper branches/crown are felled first and no floating logs remain if tool breaks
		List<BlockPos> orderedToBreak = cluster.additionalLogs;
		orderedToBreak.sort(Comparator
			.comparingInt((BlockPos pos) -> pos.getY()).reversed()
			.thenComparingDouble(pos -> -pos.distSqr(immutableOrigin)));

		ItemStack tool = player.getMainHandItem();
		boolean isCreative = player.isCreative();
		ItemStack toolCopy = isCreative ? ItemStack.EMPTY : tool.copy();

		int totalCandidates = orderedToBreak.size();
		int particleLimit = config.maxBreakParticlesPerChain;
		int particleStep = (particleLimit <= 0 || totalCandidates <= 0)
			? Integer.MAX_VALUE
			: Math.max(1, (totalCandidates + particleLimit - 1) / particleLimit);
		int particlesEmitted = 0;

		List<BlockPos> actuallyFelledLogs = new ArrayList<>(totalCandidates + 1);
		actuallyFelledLogs.add(immutableOrigin);
		int brokenCount = 0;

		for (int i = 0; i < totalCandidates; i++) {
			if (!ToolDurabilityHelper.hasDurabilityForNextBlock(player, tool, config.timberRequireAxe, config)) {
				break;
			}
			BlockPos logPos = orderedToBreak.get(i);
			if (!level.isLoaded(logPos)) {
				continue;
			}
			BlockState currentState = level.getBlockState(logPos);
			if (currentState.getBlock() != originLogBlock) {
				continue;
			}

			boolean emitParticles = particleLimit > 0
				&& particlesEmitted < particleLimit
				&& (brokenCount % particleStep == 0);
			if (breakSingleLog(level, player, logPos, currentState, tool, toolCopy, isCreative, emitParticles, config)) {
				if (emitParticles) {
					particlesEmitted++;
				}
				brokenCount++;
				actuallyFelledLogs.add(logPos);
			}
		}

		if (!isCreative && brokenCount > 0) {
			player.awardStat(Stats.BLOCK_MINED.get(originLogBlock), brokenCount);
			player.causeFoodExhaustion(0.005F * brokenCount);
		}

		if (config.leafDecayEnabled && !canopyLeaves.isEmpty()) {
			LeafDecayScheduler.scheduleTreeLeaves(level, actuallyFelledLogs, canopyLeaves, config);
		}
		return true;
	}

	private static boolean breakSingleLog(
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
			// Standard server-side block break sound/particle event (no client API coupling)
			level.levelEvent(2001, pos, Block.getId(state));
		}
		boolean removed = level.removeBlock(pos, false);
		if (!removed) {
			return false;
		}

		if (!isCreative) {
			// Block.dropResources internally invokes state.spawnAfterBreak using the running 26.x version's signature.
			LogDropContext.runWithLogDropLock(config.timberLockDropsXZ, () ->
				Block.dropResources(state, level, pos, blockEntity, player, toolCopy)
			);
			ToolDurabilityHelper.damageToolOnce(level, player, tool, config);
		}
		return true;
	}

	/**
	 * Performs a zero-allocation 26-connected BFS starting from {@code originPos} to capture 1x1 trunks,
	 * 2x2 giant trunks, and diagonal/branching logs of the same wood species, measuring vertical span (minY..maxY).
	 */
	private static TrunkCluster collectConnectedTrunkCluster(
		ServerLevel level,
		BlockPos originPos,
		Block targetLogBlock,
		TimberVeinConfig config
	) {
		int maxAdditional = Math.max(0, config.timberMaxLogs - 1);
		if (maxAdditional <= 0) {
			int y = originPos.getY();
			return new TrunkCluster(new ArrayList<>(0), y, y);
		}

		int maxRadius = config.timberMaxHorizontalRadius;
		int originX = originPos.getX();
		int originY = originPos.getY();
		int originZ = originPos.getZ();

		LongArrayFIFOQueue queue = new LongArrayFIFOQueue(64);
		LongOpenHashSet visited = new LongOpenHashSet(128);
		List<BlockPos> found = new ArrayList<>(32);
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		long originKey = originPos.asLong();
		visited.add(originKey);
		queue.enqueue(originKey);

		int minY = originY;
		int maxY = originY;

		while (!queue.isEmpty() && found.size() < maxAdditional) {
			long current = queue.dequeueLong();
			int cx = BlockPos.getX(current);
			int cy = BlockPos.getY(current);
			int cz = BlockPos.getZ(current);

			for (int dy = -1; dy <= 1; dy++) {
				int ny = cy + dy;
				// Stay at or above the player's cut height, with a 1-block allowance immediately next to origin for sloped 2x2 bases
				if (ny < originY - 1) {
					continue;
				}
				for (int dx = -1; dx <= 1; dx++) {
					int nx = cx + dx;
					int horizDistX = Math.abs(nx - originX);
					if (horizDistX > maxRadius) {
						continue;
					}
					for (int dz = -1; dz <= 1; dz++) {
						if (dx == 0 && dy == 0 && dz == 0) {
							continue;
						}
						int nz = cz + dz;
						int horizDistZ = Math.abs(nz - originZ);
						if (horizDistZ > maxRadius) {
							continue;
						}
						if (ny < originY && (horizDistX > 1 || horizDistZ > 1)) {
							continue;
						}

						long key = BlockPos.asLong(nx, ny, nz);
						if (!visited.add(key)) {
							continue;
						}

						cursor.set(nx, ny, nz);
						if (!level.isLoaded(cursor)) {
							continue;
						}
						if (level.getBlockState(cursor).getBlock() == targetLogBlock) {
							found.add(cursor.immutable());
							queue.enqueue(key);
							if (ny < minY) {
								minY = ny;
							}
							if (ny > maxY) {
								maxY = ny;
							}
							if (found.size() >= maxAdditional) {
								return new TrunkCluster(found, minY, maxY);
							}
						}
					}
				}
			}
		}

		return new TrunkCluster(found, minY, maxY);
	}

	/**
	 * Collects non-persistent leaves (as packed BlockPos longs) reachable within vanilla decay distance (<= 6)
	 * from the felled trunk cluster, bounded vertically by [minTrunkY - 1, maxTrunkY + 6].
	 * Marks all inspected coordinates in {@code visited} to avoid redundant chunk/BlockState lookups.
	 */
	private static LongArrayList collectAssociatedLeaves(
		ServerLevel level,
		List<BlockPos> trunkLogs,
		int minTrunkY,
		int maxTrunkY
	) {
		int minLeafY = minTrunkY - 1;
		int maxLeafY = maxTrunkY + LEAF_SEARCH_RADIUS;

		LongArrayFIFOQueue posQueue = new LongArrayFIFOQueue(128);
		IntArrayFIFOQueue distQueue = new IntArrayFIFOQueue(128);
		LongOpenHashSet visited = new LongOpenHashSet(Math.max(256, trunkLogs.size() * 8));
		LongArrayList leaves = new LongArrayList(128);
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		// Pre-mark all trunk logs so adjacent trunk blocks are never inspected as leaf candidates
		for (int i = 0, size = trunkLogs.size(); i < size; i++) {
			visited.add(trunkLogs.get(i).asLong());
		}

		// Seed BFS with leaves directly adjacent (26-neighborhood) to any trunk log
		for (int i = 0, size = trunkLogs.size(); i < size; i++) {
			BlockPos logPos = trunkLogs.get(i);
			int lx = logPos.getX();
			int ly = logPos.getY();
			int lz = logPos.getZ();

			for (int dy = -1; dy <= 1; dy++) {
				int ny = ly + dy;
				if (ny < minLeafY || ny > maxLeafY) {
					continue;
				}
				for (int dx = -1; dx <= 1; dx++) {
					int nx = lx + dx;
					for (int dz = -1; dz <= 1; dz++) {
						if (dx == 0 && dy == 0 && dz == 0) {
							continue;
						}
						int nz = lz + dz;
						long key = BlockPos.asLong(nx, ny, nz);
						if (!visited.add(key)) {
							continue;
						}
						cursor.set(nx, ny, nz);
						if (!level.isLoaded(cursor)) {
							continue;
						}
						BlockState state = level.getBlockState(cursor);
						if (LeafDecayScheduler.isEligibleLeaf(state)) {
							leaves.add(key);
							int stepCost = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
							if (stepCost < LEAF_SEARCH_RADIUS) {
								posQueue.enqueue(key);
								distQueue.enqueue(stepCost);
							}
							if (leaves.size() >= MAX_CANDIDATE_LEAVES) {
								return leaves;
							}
						}
					}
				}
			}
		}

		// Expand 6-way through connected leaves up to vanilla DECAY_DISTANCE - 1 (6)
		while (!posQueue.isEmpty() && leaves.size() < MAX_CANDIDATE_LEAVES) {
			long current = posQueue.dequeueLong();
			int dist = distQueue.dequeueInt();
			if (dist >= LEAF_SEARCH_RADIUS) {
				continue;
			}
			int cx = BlockPos.getX(current);
			int cy = BlockPos.getY(current);
			int cz = BlockPos.getZ(current);
			int nextDist = dist + 1;

			for (int[] d : CARDINAL_DIRS) {
				int ny = cy + d[1];
				if (ny < minLeafY || ny > maxLeafY) {
					continue;
				}
				int nx = cx + d[0];
				int nz = cz + d[2];
				long key = BlockPos.asLong(nx, ny, nz);
				if (!visited.add(key)) {
					continue;
				}
				cursor.set(nx, ny, nz);
				if (!level.isLoaded(cursor)) {
					continue;
				}
				BlockState state = level.getBlockState(cursor);
				if (LeafDecayScheduler.isEligibleLeaf(state)) {
					leaves.add(key);
					if (nextDist < LEAF_SEARCH_RADIUS) {
						posQueue.enqueue(key);
						distQueue.enqueue(nextDist);
					}
					if (leaves.size() >= MAX_CANDIDATE_LEAVES) {
						return leaves;
					}
				}
			}
		}

		return leaves;
	}

	private record TrunkCluster(List<BlockPos> additionalLogs, int minY, int maxY) {
	}
}
