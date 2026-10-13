package earthrestored.solace.fabric.startupshutdown.mixins;

import net.minecraft.entity.Entity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerEntityManager;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.eventbus.EventBusHelper;
import earthrestored.solace.fabric.eventbus.EventBusMinecraftServer;

@Mixin(MinecraftServer.class)
public class MinecraftServerMixin {
	@Inject(method = "shutdown()V", at = @At(value = "TAIL"))
	private void shutdown(CallbackInfo callbackInfo) {
		Main.LOGGER.info("Notifying server shutdown");
		EventBusHelper eventBusHelper = ((EventBusMinecraftServer) this).getEventBusHelper();
		eventBusHelper.publishJson("stopping", null);
	}

	@Mixin(ServerWorld.class)
	public interface ServerWorldAccessor {
		@Accessor("entityManager")
		ServerEntityManager<Entity> getEntityManager();
	}
}