package earthrestored.solace.fabric.startupshutdown.mixins;

import net.minecraft.server.dedicated.MinecraftDedicatedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;
import earthrestored.solace.fabric.eventbus.EventBusHelper;
import earthrestored.solace.fabric.eventbus.EventBusMinecraftServer;

@Mixin(MinecraftDedicatedServer.class)
public class MinecraftDedicatedServerMixin {
	@Inject(method = "setupServer()Z", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/dedicated/MinecraftDedicatedServer;loadWorld()V"))
	private void setupServer(CallbackInfoReturnable<Boolean> callbackInfo) {
		Main.LOGGER.info("Initializing buildplate dimension manager");
		EventBusHelper eventBusHelper = ((EventBusMinecraftServer) this).getEventBusHelper();
		BuildplateDimensionManager dimensionManager = new BuildplateDimensionManager(
				(MinecraftDedicatedServer) (Object) this, eventBusHelper);
		dimensionManager.init();
		((EventBusMinecraftServer) this).setDimensionManager(dimensionManager);

		Main.LOGGER.info("Notifying server ready");
		eventBusHelper.publishJson("started", null);
	}
}