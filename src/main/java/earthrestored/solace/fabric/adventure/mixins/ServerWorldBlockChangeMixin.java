package earthrestored.solace.fabric.adventure.mixins;

import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;

@Mixin(ServerWorld.class)
public abstract class ServerWorldBlockChangeMixin {
	@Inject(method = "onBlockChanged", at = @At("HEAD"))
	private void solace$onBlockChanged(BlockPos pos, BlockState oldBlock, BlockState newBlock, CallbackInfo ci) {
		BuildplateDimensionManager.notifyBlockChanged((ServerWorld) (Object) this, pos, oldBlock, newBlock);
	}
}
