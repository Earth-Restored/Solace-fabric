package earthrestored.solace.fabric.eventbus;

import com.google.gson.Gson;
import org.jetbrains.annotations.NotNull;

import earthrestored.solace.eventbus.client.EventBusClient;
import earthrestored.solace.eventbus.client.MessagePayload;
import earthrestored.solace.eventbus.client.Publisher;
import earthrestored.solace.eventbus.client.RequestHandler;
import earthrestored.solace.eventbus.client.RequestListener;
import earthrestored.solace.eventbus.client.RequestSender;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

public final class EventBusHelper {
	private final String queueName;
	private final EventBusClient eventBusClient;
	private final Publisher publisher;
	private final RequestSender requestSender;

	public EventBusHelper(@NotNull String address, @NotNull String queueName) {
		this.queueName = queueName;

		try {
			this.eventBusClient = EventBusClient.connectAsync(address);
		} catch (Exception exception) {
			throw new EventBusException("Could not connect to event bus", exception);
		}

		this.publisher = this.eventBusClient.addPublisher();
		this.requestSender = this.eventBusClient.addRequestSender();
	}

	public void close() {
		this.eventBusClient.close();
	}

	public String getQueueName() {
		return this.queueName;
	}

	public void publishJson(@NotNull String queueName, @NotNull String type, Object messageObject) {
		CompletableFuture<Boolean> completableFuture = this.publisher.publishAsync(queueName, type,
				new Gson().newBuilder().serializeNulls().create().toJson(messageObject));
		boolean success;
		for (;;) {
			try {
				success = completableFuture.get();
				break;
			} catch (ExecutionException exception) {
				throw new AssertionError(exception);
			} catch (InterruptedException exception) {
				continue;
			}
		}
		if (!success) {
			throw new EventBusException("Could not publish message");
		}
	}

	public void publishJson(@NotNull String type, Object messageObject) {
		this.publishJson(this.queueName, type, messageObject);
	}

	@NotNull
	public <T> CompletableFuture<T> doRequestResponseAsync(@NotNull String queueName, @NotNull String requestType,
			Object requestObject,
			@NotNull Class<T> responseClass) {
		CompletableFuture<T> completableFuture = new CompletableFuture<>();

		Gson gson = new Gson().newBuilder().serializeNulls().create();
		this.requestSender.requestAsync(queueName, requestType, gson.toJson(requestObject))
				.thenAccept(responseMessage -> {
					if (responseMessage == null) {
						completableFuture.completeExceptionally(new EventBusException("Did not receive response"));
					} else {
						try {
							T response = new Gson().fromJson(((MessagePayload.StringPayload) responseMessage).data(),
									responseClass);
							completableFuture.complete(response);
						} catch (Exception exception) {
							completableFuture.completeExceptionally(
									new EventBusException("Error receiving response", exception));
						}
					}
				});

		return completableFuture;
	}

	@NotNull
	public <T> CompletableFuture<T> doRequestResponseAsync(@NotNull String requestType, Object requestObject,
			@NotNull Class<T> responseClass) {
		return this.doRequestResponseAsync(this.queueName, requestType, requestObject, responseClass);
	}

	public <T> T doRequestResponseSync(@NotNull String queueName, @NotNull String requestType, Object requestObject,
			@NotNull Class<T> responseClass) {
		CompletableFuture<T> completableFuture = this.doRequestResponseAsync(queueName, requestType, requestObject,
				responseClass);
		for (;;) {
			try {
				T response = completableFuture.get();
				return response;
			} catch (ExecutionException exception) {
				if (exception.getCause() instanceof EventBusException) {
					throw new EventBusException("Request-response completed with exception", exception.getCause());
				} else {
					throw new AssertionError(exception);
				}
			} catch (InterruptedException exception) {
				continue;
			}
		}
	}

	public void doRequestSync(@NotNull String queueName, @NotNull String requestType, Object requestObject) {
		CompletableFuture<Boolean> completableFuture = new CompletableFuture<>();

		Gson gson = new Gson().newBuilder().serializeNulls().create();
		this.requestSender.requestAsync(queueName, requestType, gson.toJson(requestObject))
				.thenAccept(responseMessage -> {
					if (responseMessage != null) {
						completableFuture.complete(true);
					} else {
						completableFuture.complete(false);
					}
				}).exceptionally(throwable -> {
					completableFuture.complete(false);
					return null;
				});

		boolean success;
		for (;;) {
			try {
				success = completableFuture.get();
				break;
			} catch (ExecutionException exception) {
				throw new AssertionError(exception);
			} catch (InterruptedException exception) {
				continue;
			}
		}
		if (!success) {
			throw new EventBusException("Request failed: " + requestType);
		}
	}

	public void doRequestSync(@NotNull String requestType, Object requestObject) {
		this.doRequestSync(this.queueName, requestType, requestObject);
	}

	public RequestHandler addRequestHandler(@NotNull String queueName, @NotNull RequestListener listener) {
		return this.eventBusClient.addRequestHandler(queueName, listener);
	}

	public RequestHandler addRequestHandler(@NotNull RequestListener listener) {
		return this.addRequestHandler(this.queueName, listener);
	}

	public static final class EventBusException extends RuntimeException {
		private EventBusException(String message) {
			super(message);
		}

		private EventBusException(String message, Throwable cause) {
			super(message, cause);
		}
	}
}