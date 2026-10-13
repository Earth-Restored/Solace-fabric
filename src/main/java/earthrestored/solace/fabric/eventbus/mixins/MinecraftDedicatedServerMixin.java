package earthrestored.solace.fabric.eventbus.mixins;

import net.minecraft.server.dedicated.MinecraftDedicatedServer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;
import earthrestored.solace.fabric.eventbus.EventBusHelper;
import earthrestored.solace.fabric.eventbus.EventBusMinecraftServer;
import earthrestored.solace.fabric.eventbus.EventBusServerPropertiesHandler;

@Mixin(MinecraftDedicatedServer.class)
public class MinecraftDedicatedServerMixin implements EventBusMinecraftServer {
	private EventBusHelper eventBusHelper = null;
	private BuildplateDimensionManager dimensionManager = null;

	@Inject(method = "setupServer()Z", at = @At(value = "HEAD"), cancellable = true)
	private void setupServer(CallbackInfoReturnable<Boolean> callbackInfo) {
		EventBusServerPropertiesHandler eventBusServerPropertiesHandler = (EventBusServerPropertiesHandler) ((MinecraftDedicatedServer) (Object) this)
				.getProperties();
		String eventBusAddress = eventBusServerPropertiesHandler.getEventBusAddress();
		String eventBusQueueName = eventBusServerPropertiesHandler.getEventBusQueueName();
		if (eventBusAddress.isEmpty() || eventBusQueueName.isEmpty()) {
			throw new RuntimeException("Event bus address or queue name was not provided");
		}
		Main.LOGGER.info("Attempting to connect to event bus");
		this.eventBusHelper = new EventBusHelper(eventBusAddress, eventBusQueueName);
		Main.LOGGER.info("Connected to event bus");
	}

	@Inject(method = "shutdown()V", at = @At(value = "TAIL"))
	private void shutdown(CallbackInfo callbackInfo) {
		if (this.dimensionManager != null) {
			this.dimensionManager.close();
			this.dimensionManager = null;
		}

		if (this.eventBusHelper != null) {
			Main.LOGGER.info("Disconnecting from event bus");
			this.eventBusHelper.close();
			Main.LOGGER.info("Disconnected from event bus");
			this.eventBusHelper = null;
		}
	}

	@Override
	@NotNull
	public EventBusHelper getEventBusHelper() {
		if (this.eventBusHelper == null) {
			throw new IllegalStateException(
					"Attempt to get event bus helper when it is null, this should only happen during server startup/shutdown or if an error occurs");
		}
		return this.eventBusHelper;
	}

	@Override
	@Nullable
	public BuildplateDimensionManager getDimensionManager() {
		return this.dimensionManager;
	}

	@Override
	public void setDimensionManager(@Nullable BuildplateDimensionManager dimensionManager) {
		this.dimensionManager = dimensionManager;
	}
}