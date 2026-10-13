package earthrestored.solace.fabric.eventbus;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;

public interface EventBusMinecraftServer {
	@NotNull
	EventBusHelper getEventBusHelper();

	@Nullable
	BuildplateDimensionManager getDimensionManager();

	void setDimensionManager(@Nullable BuildplateDimensionManager dimensionManager);
}