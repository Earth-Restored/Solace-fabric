package earthrestored.solace.fabric.stats;

import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;
import earthrestored.solace.fabric.eventbus.EventBusHelper;
import earthrestored.solace.fabric.playerid.EarthPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class PlayerSessionStatsTracker {
	private static final String BUILDPLATE_PREFIX = "buildplate_";
	private static final long SYNC_FLUSH_TIMEOUT_SECONDS = 5L;

	private record SessionKey(
			@NotNull String instanceId,
			@NotNull String playerId) {
	}

	private static final class MutableStats {
		long blocksPlaced;
		long toolsBroken;
		long mobsKilled;
	}

	private record PlayerSessionStatsRequest(
			String instanceId,
			String playerId,
			long blocksPlaced,
			long toolsBroken,
			long mobsKilled) {
	}

	private static final ConcurrentHashMap<SessionKey, MutableStats> pendingStats = new ConcurrentHashMap<>();

	private PlayerSessionStatsTracker() {
	}

	public static void recordBlockPlaced(@NotNull ServerPlayerEntity player) {
		SessionKey key = resolveKey(player);
		if (key != null) {
			record(key, 1L, 0L, 0L);
		}
	}

	public static void recordToolBroken(@NotNull ServerPlayerEntity player, int amount) {
		if (amount <= 0) {
			return;
		}
		SessionKey key = resolveKey(player);
		if (key != null) {
			record(key, 0L, amount, 0L);
		}
	}

	public static void recordMobKilled(@NotNull ServerPlayerEntity player) {
		SessionKey key = resolveKey(player);
		if (key != null) {
			record(key, 0L, 0L, 1L);
		}
	}

	public static void flushPlayer(@NotNull ServerPlayerEntity player, @NotNull EventBusHelper eventBusHelper) {
		SessionKey key = resolveKey(player);
		if (key != null) {
			flushKeyAsync(key, eventBusHelper);
		}
	}

	public static void flushInstance(@NotNull String instanceId, @NotNull EventBusHelper eventBusHelper) {
		List<CompletableFuture<Void>> futures = new ArrayList<>();
		for (SessionKey key : pendingStats.keySet()) {
			if (key.instanceId().equals(instanceId)) {
				CompletableFuture<Void> future = flushKeyAsync(key, eventBusHelper);
				if (future != null) {
					futures.add(future);
				}
			}
		}
		awaitFutures(futures, "instance " + instanceId);
	}

	public static void flushAll(@NotNull EventBusHelper eventBusHelper) {
		for (SessionKey key : pendingStats.keySet()) {
			flushKeyAsync(key, eventBusHelper);
		}
	}

	public static void flushAllSync(@NotNull EventBusHelper eventBusHelper) {
		List<CompletableFuture<Void>> futures = new ArrayList<>();
		for (SessionKey key : pendingStats.keySet()) {
			CompletableFuture<Void> future = flushKeyAsync(key, eventBusHelper);
			if (future != null) {
				futures.add(future);
			}
		}
		awaitFutures(futures, "shutdown");
	}

	private static void record(@NotNull SessionKey key, long blocksPlaced, long toolsBroken, long mobsKilled) {
		if (blocksPlaced <= 0L && toolsBroken <= 0L && mobsKilled <= 0L) {
			return;
		}
		pendingStats.compute(key, (ignored, existing) -> {
			MutableStats stats = existing != null ? existing : new MutableStats();
			stats.blocksPlaced += blocksPlaced;
			stats.toolsBroken += toolsBroken;
			stats.mobsKilled += mobsKilled;
			return stats;
		});
	}

	private static @Nullable CompletableFuture<Void> flushKeyAsync(@NotNull SessionKey key, @NotNull EventBusHelper eventBusHelper) {
		final long[] drained = new long[3];
		pendingStats.computeIfPresent(key, (ignored, stats) -> {
			drained[0] = stats.blocksPlaced;
			drained[1] = stats.toolsBroken;
			drained[2] = stats.mobsKilled;
			stats.blocksPlaced = 0L;
			stats.toolsBroken = 0L;
			stats.mobsKilled = 0L;
			return null;
		});

		long blocksPlaced = drained[0];
		long toolsBroken = drained[1];
		long mobsKilled = drained[2];

		if (blocksPlaced <= 0L && toolsBroken <= 0L && mobsKilled <= 0L) {
			return null;
		}

		PlayerSessionStatsRequest payload = new PlayerSessionStatsRequest(
				key.instanceId(),
				key.playerId(),
				blocksPlaced,
				toolsBroken,
				mobsKilled);

		return CompletableFuture.runAsync(() -> {
			try {
				eventBusHelper.doRequestSync(BuildplateDimensionManager.CENTRAL_QUEUE, "playerSessionStats", payload);
			} catch (Exception exception) {
				record(key, blocksPlaced, toolsBroken, mobsKilled);
				Main.LOGGER.warn("Failed to flush player session stats for player {} in instance {}", key.playerId(), key.instanceId(), exception);
			}
		});
	}

	private static void awaitFutures(@NotNull List<CompletableFuture<Void>> futures, @NotNull String context) {
		if (futures.isEmpty()) {
			return;
		}
		try {
			CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
					.get(SYNC_FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			Main.LOGGER.warn("Interrupted while waiting for player session stats flush ({})", context, exception);
		} catch (Exception exception) {
			Main.LOGGER.warn("Timed out or failed waiting for player session stats flush ({})", context, exception);
		}
	}

	private static @Nullable SessionKey resolveKey(@NotNull ServerPlayerEntity player) {
		String earthPlayerId = ((EarthPlayer) player).getEarthPlayerId();
		if (earthPlayerId == null || earthPlayerId.isEmpty()) {
			return null;
		}
		ServerWorld world = player.getServerWorld();
		String worldPath = world.getRegistryKey().getValue().getPath();
		if (!worldPath.startsWith(BUILDPLATE_PREFIX)) {
			return null;
		}
		String instanceId = worldPath.substring(BUILDPLATE_PREFIX.length());
		if (instanceId.isEmpty()) {
			return null;
		}
		return new SessionKey(instanceId, earthPlayerId);
	}
}
