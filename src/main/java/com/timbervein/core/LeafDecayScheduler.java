package com.timbervein.core;

import com.timbervein.config.TimberVeinConfig;
import com.timbervein.config.TimberVeinConfigManager;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * TPS/MSPT-safe leaf decay scheduler that naturally decays all unsupported leaves of a felled tree
 * within the configured target duration (default: 60 ticks = 3.0 seconds), using vanilla loot drops
 * and distance/persistence rules with primitive fastutil queues and fair multi-tree budget distribution.
 */
public final class LeafDecayScheduler {
	/**
	 * Vanilla LeavesBlock distance propagation can bounce across thick 2x2 canopies for ~10-12 ticks.
	 * Waiting up to 12 ticks (0.6s) lets distance updates settle cleanly while leaving 48 ticks (2.4s) inside
	 * the default 60-tick (3.0s) decay window, preserving neighboring trees' supported leaves.
	 */
	private static final int DISTANCE_SETTLE_TICKS = 12;
	private static final int ZONE_PADDING = LeavesBlock.DECAY_DISTANCE;

	private static final Map<ResourceKey<Level>, List<TreeDecayTask>> TASKS_BY_DIMENSION = new HashMap<>();

	private LeafDecayScheduler() {
	}

	/**
	 * Fast O(1) check used by {@link com.timbervein.mixin.LeavesBlockMixin} to skip all work when idle.
	 */
	public static boolean hasActiveTasks(ServerLevel level) {
		if (level == null || TASKS_BY_DIMENSION.isEmpty()) {
			return false;
		}
		List<TreeDecayTask> tasks = TASKS_BY_DIMENSION.get(level.dimension());
		return tasks != null && !tasks.isEmpty();
	}

	/**
	 * Schedules all candidate non-persistent leaves (packed BlockPos longs) associated with a felled tree.
	 * Shuffles {@code candidateLeaves} in-place to avoid allocating a duplicate list.
	 */
	public static void scheduleTreeLeaves(
		ServerLevel level,
		Collection<BlockPos> felledLogs,
		LongArrayList candidateLeaves,
		TimberVeinConfig config
	) {
		if (level == null || config == null || !config.leafDecayEnabled) {
			return;
		}
		if (felledLogs == null || felledLogs.isEmpty()) {
			return;
		}

		int minX = Integer.MAX_VALUE;
		int minY = Integer.MAX_VALUE;
		int minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE;
		int maxY = Integer.MIN_VALUE;
		int maxZ = Integer.MIN_VALUE;

		for (BlockPos log : felledLogs) {
			int x = log.getX();
			int y = log.getY();
			int z = log.getZ();
			if (x < minX) minX = x;
			if (y < minY) minY = y;
			if (z < minZ) minZ = z;
			if (x > maxX) maxX = x;
			if (y > maxY) maxY = y;
			if (z > maxZ) maxZ = z;
		}

		int leafCount = candidateLeaves == null ? 0 : candidateLeaves.size();
		for (int i = 0; i < leafCount; i++) {
			long packed = candidateLeaves.getLong(i);
			int x = BlockPos.getX(packed);
			int y = BlockPos.getY(packed);
			int z = BlockPos.getZ(packed);
			if (x < minX) minX = x;
			if (y < minY) minY = y;
			if (z < minZ) minZ = z;
			if (x > maxX) maxX = x;
			if (y > maxY) maxY = y;
			if (z > maxZ) maxZ = z;
		}

		long now = level.getGameTime();
		int targetTicks = Math.max(10, config.leafDecayTargetTicks);
		int settleTicks = Math.min(DISTANCE_SETTLE_TICKS, Math.max(2, targetTicks / 4));
		TreeDecayTask task = new TreeDecayTask(
			minX - ZONE_PADDING,
			minY - 2,
			minZ - ZONE_PADDING,
			maxX + ZONE_PADDING,
			maxY + ZONE_PADDING,
			maxZ + ZONE_PADDING,
			now + settleTicks,
			now + targetTicks,
			Math.max(16, leafCount)
		);

		if (leafCount > 0) {
			// In-place Fisher-Yates shuffle for natural visual decay pattern with zero extra allocation
			Random rng = new Random(now ^ leafCount);
			for (int i = leafCount - 1; i > 0; i--) {
				int j = rng.nextInt(i + 1);
				long tmp = candidateLeaves.getLong(i);
				candidateLeaves.set(i, candidateLeaves.getLong(j));
				candidateLeaves.set(j, tmp);
			}
			for (int i = 0; i < leafCount; i++) {
				task.enqueue(candidateLeaves.getLong(i));
			}
		}

		TASKS_BY_DIMENSION
			.computeIfAbsent(level.dimension(), k -> new ArrayList<>())
			.add(task);
	}

	/**
	 * Hook called from {@link com.timbervein.mixin.LeavesBlockMixin} when vanilla leaf distance updates
	 * transition a non-persistent leaf to decaying state (DISTANCE >= 7).
	 */
	public static void onLeafBecameDecaying(ServerLevel level, BlockPos pos) {
		if (level == null || pos == null || TASKS_BY_DIMENSION.isEmpty()) {
			return;
		}
		List<TreeDecayTask> tasks = TASKS_BY_DIMENSION.get(level.dimension());
		if (tasks == null || tasks.isEmpty()) {
			return;
		}
		long now = level.getGameTime();
		int x = pos.getX();
		int y = pos.getY();
		int z = pos.getZ();
		long packed = pos.asLong();
		for (int i = 0, size = tasks.size(); i < size; i++) {
			TreeDecayTask task = tasks.get(i);
			if (now <= task.deadlineTick + 10 && task.contains(x, y, z)) {
				task.enqueue(packed);
				return;
			}
		}
	}

	/**
	 * Advances scheduled leaf decay across all dimensions within strict per-tree and global tick budgets,
	 * fairly distributing the global budget across concurrent trees so no tree is starved.
	 */
	public static void onServerTick(MinecraftServer server) {
		if (server == null || TASKS_BY_DIMENSION.isEmpty()) {
			return;
		}
		TimberVeinConfig config = TimberVeinConfigManager.get();
		if (!config.leafDecayEnabled) {
			TASKS_BY_DIMENSION.clear();
			return;
		}

		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		Iterator<Map.Entry<ResourceKey<Level>, List<TreeDecayTask>>> dimIter = TASKS_BY_DIMENSION.entrySet().iterator();
		while (dimIter.hasNext()) {
			Map.Entry<ResourceKey<Level>, List<TreeDecayTask>> entry = dimIter.next();
			ServerLevel level = server.getLevel(entry.getKey());
			if (level == null) {
				dimIter.remove();
				continue;
			}

			List<TreeDecayTask> tasks = entry.getValue();
			if (tasks.isEmpty()) {
				dimIter.remove();
				continue;
			}

			long now = level.getGameTime();

			// Prune finished/expired empty tasks and gather ready tasks for fair budget allocation
			List<TreeDecayTask> readyTasks = new ArrayList<>(tasks.size());
			Iterator<TreeDecayTask> pruneIter = tasks.iterator();
			while (pruneIter.hasNext()) {
				TreeDecayTask task = pruneIter.next();
				if (now < task.decayStartTick) {
					continue;
				}
				if (task.queue.isEmpty()) {
					if (now >= task.deadlineTick) {
						pruneIter.remove();
					}
					continue;
				}
				readyTasks.add(task);
			}

			int readyCount = readyTasks.size();
			if (readyCount > 0) {
				int[] desired = new int[readyCount];
				int[] ticksLeftArr = new int[readyCount];
				int[] granted = new int[readyCount];

				for (int i = 0; i < readyCount; i++) {
					TreeDecayTask task = readyTasks.get(i);
					int ticksLeft = Math.max(1, (int) (task.deadlineTick - now));
					ticksLeftArr[i] = ticksLeft;
					int needed = (task.queue.size() + ticksLeft - 1) / ticksLeft;
					desired[i] = Math.min(config.leafDecayMaxPerTick, Math.max(1, needed));
				}

				// Pass 1: Fair share allocation so concurrent trees progress evenly
				int remainingGlobal = config.leafDecayGlobalTickBudget;
				int remainingTasks = readyCount;
				for (int i = 0; i < readyCount && remainingGlobal > 0; i++) {
					int fairShare = Math.max(1, remainingGlobal / remainingTasks);
					int give = Math.min(desired[i], Math.min(fairShare, remainingGlobal));
					granted[i] = give;
					remainingGlobal -= give;
					remainingTasks--;
				}

				// Pass 2: Redistribute unused global budget to tasks still below their desired target
				if (remainingGlobal > 0) {
					for (int i = 0; i < readyCount && remainingGlobal > 0; i++) {
						int deficit = desired[i] - granted[i];
						if (deficit > 0) {
							int extra = Math.min(deficit, remainingGlobal);
							granted[i] += extra;
							remainingGlobal -= extra;
						}
					}
				}

				// Execute allocated leaf decays per task
				for (int i = 0; i < readyCount; i++) {
					int allowed = granted[i];
					if (allowed <= 0) {
						continue;
					}
					TreeDecayTask task = readyTasks.get(i);
					int ticksLeft = ticksLeftArr[i];
					processTaskLeaves(level, task, allowed, ticksLeft, cursor);
				}

				// Clean up tasks that just emptied and reached deadline
				tasks.removeIf(task -> task.queue.isEmpty() && now >= task.deadlineTick);
			}

			if (tasks.isEmpty()) {
				dimIter.remove();
			}
		}
	}

	private static void processTaskLeaves(
		ServerLevel level,
		TreeDecayTask task,
		int allowed,
		int ticksLeft,
		BlockPos.MutableBlockPos cursor
	) {
		int processed = 0;
		while (processed < allowed && !task.queue.isEmpty()) {
			long packed = task.pollNext();
			cursor.set(packed);
			if (!level.isLoaded(cursor)) {
				continue;
			}

			BlockState state = level.getBlockState(cursor);
			if (!isEligibleLeaf(state)) {
				continue;
			}

			int distance = state.getValue(LeavesBlock.DISTANCE);
			if (distance < LeavesBlock.DECAY_DISTANCE) {
				// Leaf might still be propagating distance, or might belong to an adjacent surviving tree.
				// Re-queue at most once if time remains; if it later reaches DISTANCE==7, LeavesBlockMixin re-enqueues it.
				if (ticksLeft > 4 && task.retried.add(packed)) {
					task.enqueue(packed);
				}
				continue;
			}

			// Allocate immutable BlockPos only when actually decaying this leaf
			BlockPos decayPos = cursor.immutable();
			Block.dropResources(state, level, decayPos);
			level.removeBlock(decayPos, false);
			processed++;
		}
	}

	public static int getActiveTaskCount() {
		int total = 0;
		for (List<TreeDecayTask> tasks : TASKS_BY_DIMENSION.values()) {
			total += tasks.size();
		}
		return total;
	}

	public static void clearAll() {
		TASKS_BY_DIMENSION.clear();
	}

	public static boolean isEligibleLeaf(BlockState state) {
		if (state == null || state.isAir()) {
			return false;
		}
		if (!(state.getBlock() instanceof LeavesBlock) && !state.is(BlockTags.LEAVES)) {
			return false;
		}
		if (!state.hasProperty(LeavesBlock.PERSISTENT) || !state.hasProperty(LeavesBlock.DISTANCE)) {
			return false;
		}
		return !state.getValue(LeavesBlock.PERSISTENT);
	}

	private static final class TreeDecayTask {
		final int minX;
		final int minY;
		final int minZ;
		final int maxX;
		final int maxY;
		final int maxZ;
		final long decayStartTick;
		final long deadlineTick;
		final LongArrayFIFOQueue queue;
		final LongOpenHashSet inQueue;
		final LongOpenHashSet retried = new LongOpenHashSet();

		TreeDecayTask(
			int minX,
			int minY,
			int minZ,
			int maxX,
			int maxY,
			int maxZ,
			long decayStartTick,
			long deadlineTick,
			int initialCapacity
		) {
			this.minX = minX;
			this.minY = minY;
			this.minZ = minZ;
			this.maxX = maxX;
			this.maxY = maxY;
			this.maxZ = maxZ;
			this.decayStartTick = decayStartTick;
			this.deadlineTick = deadlineTick;
			this.queue = new LongArrayFIFOQueue(initialCapacity);
			this.inQueue = new LongOpenHashSet(initialCapacity);
		}

		boolean contains(int x, int y, int z) {
			return x >= minX && x <= maxX
				&& y >= minY && y <= maxY
				&& z >= minZ && z <= maxZ;
		}

		void enqueue(long packedPos) {
			if (inQueue.add(packedPos)) {
				queue.enqueue(packedPos);
			}
		}

		long pollNext() {
			long packed = queue.dequeueLong();
			inQueue.remove(packed);
			return packed;
		}
	}
}
