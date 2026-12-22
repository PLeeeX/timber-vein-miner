package com.timbervein.mixin;

import com.timbervein.core.LogDropContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.gamerules.GameRules;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Intercepts {@link Block#popResource(Level, BlockPos, ItemStack)} ONLY when {@link LogDropContext}
 * is active for Timber log breaking, spawning the log drop centered on the broken block's XZ
 * coordinates with zero horizontal velocity (vx = 0, vz = 0).
 * Ore drops and leaf drops are completely untouched (100% vanilla).
 */
@Mixin(Block.class)
public abstract class BlockDropMixin {
	private static final double ITEM_HALF_HEIGHT_OFFSET = 0.125D;

	@Inject(
		method = "popResource(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)V",
		at = @At("HEAD"),
		cancellable = true
	)
	private static void timbervein$lockLogDropXZ(Level level, BlockPos pos, ItemStack stack, CallbackInfo ci) {
		if (!LogDropContext.isLogDropXZLocked()) {
			return;
		}
		if (!(level instanceof ServerLevel serverLevel) || stack == null || stack.isEmpty()) {
			return;
		}
		if (!Boolean.TRUE.equals(serverLevel.getGameRules().get(GameRules.BLOCK_DROPS))) {
			ci.cancel();
			return;
		}

		double x = pos.getX() + 0.5D;
		double y = pos.getY() + 0.5D - ITEM_HALF_HEIGHT_OFFSET;
		double z = pos.getZ() + 0.5D;

		ItemEntity itemEntity = new ItemEntity(serverLevel, x, y, z, stack, 0.0D, 0.0D, 0.0D);
		itemEntity.setDefaultPickUpDelay();
		serverLevel.addFreshEntity(itemEntity);
		ci.cancel();
	}
}
