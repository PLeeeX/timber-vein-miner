package com.timbervein.core;

import net.minecraft.core.BlockPos;

/**
 * Thread-local context active ONLY while Timber is breaking a log block with XZ drop locking enabled.
 * Read by {@link com.timbervein.mixin.BlockDropMixin} to keep log drops at exact broken XZ coordinates
 * with zero horizontal velocity, while leaving ore and leaf drops completely vanilla.
 */
public final class LogDropContext {
	private static final ThreadLocal<Integer> LOCK_DEPTH = ThreadLocal.withInitial(() -> 0);
	private static final ThreadLocal<BlockPos> ORIGIN_PENDING_POS = new ThreadLocal<>();
	private static volatile boolean dirty = false;

	private LogDropContext() {
	}

	public static boolean isLogDropXZLocked() {
		if (!dirty) {
			return false;
		}
		return LOCK_DEPTH.get() > 0 || ORIGIN_PENDING_POS.get() != null;
	}

	/**
	 * Marks that the player's origin log break should lock its drops to XZ.
	 * Must be paired with {@link #clearOriginLogBreak()} in AFTER and CANCELED handlers.
	 */
	public static void markOriginLogBreak(BlockPos pos) {
		if (pos == null) {
			clearOriginLogBreak();
			return;
		}
		dirty = true;
		ORIGIN_PENDING_POS.set(pos.immutable());
	}

	public static void clearOriginLogBreak() {
		if (!dirty) {
			return;
		}
		ORIGIN_PENDING_POS.remove();
		if (LOCK_DEPTH.get() <= 0) {
			LOCK_DEPTH.remove();
			dirty = false;
		}
	}

	/**
	 * Executes an action while log XZ drop lock is enabled.
	 */
	public static void runWithLogDropLock(boolean enabled, Runnable action) {
		if (!enabled) {
			action.run();
			return;
		}
		dirty = true;
		int depth = LOCK_DEPTH.get();
		LOCK_DEPTH.set(depth + 1);
		try {
			action.run();
		} finally {
			if (depth <= 0) {
				LOCK_DEPTH.remove();
				if (ORIGIN_PENDING_POS.get() == null) {
					dirty = false;
				}
			} else {
				LOCK_DEPTH.set(depth);
			}
		}
	}

	/**
	 * Safety cleanup called at the end of server ticks; no-ops in O(1) when context was untouched.
	 */
	public static void resetSafety() {
		if (!dirty) {
			return;
		}
		LOCK_DEPTH.remove();
		ORIGIN_PENDING_POS.remove();
		dirty = false;
	}
}
