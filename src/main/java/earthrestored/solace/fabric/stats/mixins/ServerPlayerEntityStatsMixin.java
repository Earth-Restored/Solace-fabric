package earthrestored.solace.fabric.stats.mixins;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.stat.Stat;
import net.minecraft.stat.Stats;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import earthrestored.solace.fabric.stats.PlayerSessionStatsTracker;

@Mixin(ServerPlayerEntity.class)
public abstract class ServerPlayerEntityStatsMixin {
	@Inject(method = "increaseStat(Lnet/minecraft/stat/Stat;I)V", at = @At("HEAD"))
	private void solace$onIncreaseStat(Stat<?> stat, int amount, CallbackInfo callbackInfo) {
		if (amount > 0 && stat.getType() == Stats.BROKEN) {
			PlayerSessionStatsTracker.recordToolBroken((ServerPlayerEntity) (Object) this, amount);
		}
	}
}
