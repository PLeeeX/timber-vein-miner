package com.timbervein.mixin;

import com.timbervein.core.LeafDecayScheduler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hooks vanilla {@link LeavesBlock#tick} after distance propagation completes so any non-persistent
 * leaf reaching DECAY_DISTANCE (7) inside an active felled-tree region is funnelled into the
 * TPS-safe {@link LeafDecayScheduler} to finish natural decay within the target window (<= 3 seconds).
 * Returns immediately in O(1) when no decay tasks are active in the current dimension.
 */
@Mixin(LeavesBlock.class)
public abstract class LeavesBlockMixin {
	@Inject(method = "tick", at = @At("TAIL"))
	private void timbervein$onLeafDistanceUpdated(
		BlockState state,
		ServerLevel level,
		BlockPos pos,
		RandomSource random,
		CallbackInfo ci
	) {
		if (!LeafDecayScheduler.hasActiveTasks(level)) {
			return;
		}
		BlockState updated = level.getBlockState(pos);
		if (LeafDecayScheduler.isEligibleLeaf(updated)
			&& updated.getValue(LeavesBlock.DISTANCE) >= LeavesBlock.DECAY_DISTANCE) {
			LeafDecayScheduler.onLeafBecameDecaying(level, pos);
		}
	}
}
