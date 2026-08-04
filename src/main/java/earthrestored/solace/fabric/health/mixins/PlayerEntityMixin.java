package earthrestored.solace.fabric.health.mixins;

import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.FoodComponent;
import net.minecraft.entity.player.HungerManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import earthrestored.solace.fabric.boosts.BoostStatusEffects;

@Mixin(PlayerEntity.class)
public class PlayerEntityMixin {
	@Overwrite
	public boolean canConsume(boolean ignoreHunger) {
		if (ignoreHunger) {
			return true;
		} else {
			return ((PlayerEntity) (Object) this).getHealth() < ((PlayerEntity) (Object) this).getMaxHealth();
		}
	}

	@Redirect(method = "eatFood(Lnet/minecraft/world/World;Lnet/minecraft/item/ItemStack;)Lnet/minecraft/item/ItemStack;", at = @At(value = "INVOKE", target = "Lnet/minecraft/entity/player/HungerManager;eat(Lnet/minecraft/item/Item;Lnet/minecraft/item/ItemStack;)V"))
	public void eat(HungerManager hungerManager, Item item, ItemStack itemStack) {
		FoodComponent food = itemStack.get(DataComponentTypes.FOOD);

		if (food != null) {
			float health = food.nutrition();

			PlayerEntity player = (PlayerEntity) (Object) this;

			if (player.hasStatusEffect(BoostStatusEffects.EATING)) {
				int level = player.getStatusEffect(BoostStatusEffects.EATING).getAmplifier() + 1;
				health *= 1.0F + level * 0.25F;
			}

			player.heal(health);
		}
	}
}
