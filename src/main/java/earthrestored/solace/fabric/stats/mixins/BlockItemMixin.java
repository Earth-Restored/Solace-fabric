package earthrestored.solace.fabric.stats.mixins;

import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import earthrestored.solace.fabric.stats.PlayerSessionStatsTracker;

@Mixin(BlockItem.class)
public abstract class BlockItemMixin {
	@Inject(method = "place(Lnet/minecraft/item/ItemPlacementContext;)Lnet/minecraft/util/ActionResult;", at = @At("RETURN"))
	private void solace$onBlockPlaced(ItemPlacementContext context, CallbackInfoReturnable<ActionResult> callbackInfo) {
		if (!context.getWorld().isClient()
				&& callbackInfo.getReturnValue() != null
				&& callbackInfo.getReturnValue().isAccepted()
				&& context.getPlayer() instanceof ServerPlayerEntity player) {
			PlayerSessionStatsTracker.recordBlockPlaced(player);
		}
	}
}
