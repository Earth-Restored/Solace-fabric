package earthrestored.solace.fabric.eventbus;

import org.jetbrains.annotations.NotNull;

public interface EventBusMinecraftServer
{
	@NotNull
	EventBusHelper getEventBusHelper();
}