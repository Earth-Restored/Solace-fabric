package earthrestored.solace.fabric.adventure.mixins;

import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;

@Mixin(PlayerEntity.class)
public abstract class PlayerEatFoodMixin {
	@Inject(method = "eatFood(Lnet/minecraft/world/World;Lnet/minecraft/item/ItemStack;)Lnet/minecraft/item/ItemStack;", at = @At("HEAD"))
	private void solace$onEatFood(World world, ItemStack stack, CallbackInfoReturnable<ItemStack> cir) {
		if (world instanceof ServerWorld serverWorld && !stack.isEmpty()) {
			BuildplateDimensionManager.notifyItemConsumed(serverWorld, stack);
		}
	}
}
