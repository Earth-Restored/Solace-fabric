package earthrestored.solace.fabric.eventbus;

public interface EventBusServerPropertiesHandler
{
	String getEventBusAddress();

	String getEventBusQueueName();
}