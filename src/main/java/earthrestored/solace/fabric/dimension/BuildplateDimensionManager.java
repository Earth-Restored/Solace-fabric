package earthrestored.solace.fabric.dimension;

import com.google.gson.Gson;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.network.packet.s2c.play.WorldTimeUpdateS2CPacket;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameRules;
import net.minecraft.world.dimension.DimensionTypes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import xyz.nucleoid.fantasy.Fantasy;
import xyz.nucleoid.fantasy.RuntimeWorldConfig;
import xyz.nucleoid.fantasy.RuntimeWorldHandle;
import xyz.nucleoid.fantasy.util.VoidChunkGenerator;

import earthrestored.solace.buildplate.connector.model.CreateDimensionRequest;
import earthrestored.solace.buildplate.connector.model.InventoryType;
import earthrestored.solace.buildplate.connector.model.RequestWithInstanceId;
import earthrestored.solace.buildplate.connector.model.UnloadDimensionRequest;
import earthrestored.solace.buildplate.connector.model.WorldSavedMessage;
import earthrestored.solace.eventbus.client.MessagePayload;
import earthrestored.solace.eventbus.client.RequestEvent;
import earthrestored.solace.eventbus.client.RequestHandler;
import earthrestored.solace.eventbus.client.RequestListener;
import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.adventure.AdventureChestBreakHandler;
import earthrestored.solace.fabric.adventure.AdventureRuntime;
import earthrestored.solace.fabric.adventure.BannerMessagePayload;
import earthrestored.solace.fabric.adventure.GuestJoinRequestPayload;
import earthrestored.solace.fabric.adventure.GuestJoinResponsePayload;
import earthrestored.solace.fabric.adventure.MultiplayerUpdatePayload;
import earthrestored.solace.fabric.eventbus.EventBusHelper;
import earthrestored.solace.fabric.playerid.EarthPlayer;
import earthrestored.solace.fabric.startupshutdown.mixins.MinecraftServerMixin;
import earthrestored.solace.fabric.stats.PlayerSessionStatsTracker;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public class BuildplateDimensionManager {
	public static final String CENTRAL_QUEUE = "buildplates";

	private final MinecraftServer server;
	private final EventBusHelper eventBusHelper;
	private RequestHandler requestHandler;

	private final Map<String, DimensionContext> dimensions = new ConcurrentHashMap<>();

	public record DimensionContext(
			@NotNull String instanceId,
			@NotNull RuntimeWorldHandle handle,
			boolean survival,
			boolean night,
			boolean saveEnabled,
			@NotNull InventoryType inventoryType,
			@Nullable AdventureRuntime adventureRuntime) {
	}

	private record AdventureMobKilledRequest(
			String instanceId,
			String killerPlayerId,
			String entityId) {
	}

	private static boolean hooksRegistered = false;
	private static volatile BuildplateDimensionManager activeInstance = null;
	private static int statsFlushTickCounter = 0;

	public BuildplateDimensionManager(@NotNull MinecraftServer server, @NotNull EventBusHelper eventBusHelper) {
		this.server = server;
		this.eventBusHelper = eventBusHelper;
	}

	public static @Nullable BuildplateDimensionManager getActiveInstance() {
		return activeInstance;
	}

	public static void notifyBlockChanged(@NotNull ServerWorld world, @NotNull BlockPos pos, @NotNull BlockState oldState, @NotNull BlockState newState) {
		BuildplateDimensionManager manager = activeInstance;
		if (manager == null) {
			return;
		}
		AdventureRuntime runtime = manager.getAdventureRuntime(world);
		if (runtime == null) {
			return;
		}
		runtime.onBlockStateChanged(pos, oldState, newState);
		if (oldState.isAir() && !newState.isAir()) {
			runtime.onBlockPlaced(pos, newState);
		}
	}

	public static void notifyItemConsumed(@NotNull ServerWorld world, @NotNull ItemStack stack) {
		BuildplateDimensionManager manager = activeInstance;
		if (manager == null || stack.isEmpty()) {
			return;
		}
		AdventureRuntime runtime = manager.getAdventureRuntime(world);
		if (runtime == null) {
			return;
		}
		runtime.onItemConsumed(stack.getItem());
	}

	public void init() {
		activeInstance = this;
		ServerWorld overworld = this.server.getOverworld();
		if (overworld != null) {
			overworld.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, this.server);
			overworld.setTimeOfDay(6000L);
		}
		BannerMessagePayload.register();
		MultiplayerUpdatePayload.register();
		GuestJoinRequestPayload.register();
		GuestJoinResponsePayload.register();
		AdventureChestBreakHandler.register(this, this.eventBusHelper);
		if (!hooksRegistered) {
			hooksRegistered = true;
			ServerPlayNetworking.registerGlobalReceiver(GuestJoinResponsePayload.ID, (payload, context) -> {
				ServerPlayerEntity host = context.player();
				String guestId = payload.guestPlayerId();
				boolean allowed = payload.allowed();
				if (allowed || guestId == null || guestId.isEmpty()) {
					return;
				}
				host.getServer().execute(() -> {
					ServerWorld world = host.getServerWorld();
					if (world.getPlayers().isEmpty() || world.getPlayers().get(0) != host) {
						Main.LOGGER.warn("Ignoring GuestJoinResponsePayload from non-host player {}", host.getName().getString());
						return;
					}
					for (ServerPlayerEntity p : world.getPlayers()) {
						if (p != host && (guestId.equalsIgnoreCase(p.getUuidAsString()) || guestId.equalsIgnoreCase(p.getName().getString()))) {
							Main.LOGGER.info("Host {} declined guest {}; disconnecting guest", host.getName().getString(), p.getName().getString());
							p.networkHandler.disconnect(Text.literal("Host declined join request"));
							break;
						}
					}
				});
			});
			ServerPlayConnectionEvents.JOIN.register((handler, sender, srv) -> {
				ServerPlayerEntity joined = handler.getPlayer();
				ServerWorld world = joined.getServerWorld();
				BuildplateDimensionManager manager = activeInstance;
				if (manager != null) {
					DimensionContext ctx = manager.getDimension(world);
					if (ctx != null) {
						long targetTime = ctx.night() ? 18000L : 6000L;
						joined.networkHandler.sendPacket(new WorldTimeUpdateS2CPacket(world.getTime(), targetTime, false));
					}
					if (manager.getAdventureRuntime(world) != null) {
						MultiplayerUpdatePayload.broadcastForWorld(world, null);
					}
					if (world.getPlayers().size() > 1) {
						ServerPlayerEntity host = world.getPlayers().get(0);
						if (host != joined) {
							GuestJoinRequestPayload.send(host, joined.getUuidAsString(), joined.getName().getString());
						}
					}
				}
			});
			ServerPlayConnectionEvents.DISCONNECT.register((handler, minecraftServer) -> {
				ServerPlayerEntity disconnected = handler.getPlayer();
				ServerWorld world = disconnected.getServerWorld();
				BuildplateDimensionManager manager = activeInstance;
				if (manager != null) {
					PlayerSessionStatsTracker.flushPlayer(disconnected, manager.eventBusHelper);
					if (manager.getAdventureRuntime(world) != null) {
						MultiplayerUpdatePayload.broadcastForWorld(world, disconnected);
					}
				}
			});
			ServerTickEvents.END_SERVER_TICK.register(minecraftServer -> {
				BuildplateDimensionManager manager = activeInstance;
				if (manager != null && ++statsFlushTickCounter >= 600) {
					statsFlushTickCounter = 0;
					PlayerSessionStatsTracker.flushAll(manager.eventBusHelper);
				}
			});
			ServerTickEvents.END_WORLD_TICK.register(world -> {
				BuildplateDimensionManager manager = activeInstance;
				AdventureRuntime runtime = manager != null ? manager.getAdventureRuntime(world) : null;
				if (runtime != null) {
					runtime.tick();
				}
			});
			PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
				if (world instanceof ServerWorld serverWorld) {
					BuildplateDimensionManager manager = activeInstance;
					AdventureRuntime runtime = manager != null ? manager.getAdventureRuntime(serverWorld) : null;
					if (runtime != null) {
						runtime.onBlockBroken(pos, state);
					}
				}
			});
			UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
				if (hand == Hand.MAIN_HAND && world instanceof ServerWorld serverWorld) {
					BuildplateDimensionManager manager = activeInstance;
					AdventureRuntime runtime = manager != null ? manager.getAdventureRuntime(serverWorld) : null;
					if (runtime != null) {
						runtime.onInteract(hitResult.getBlockPos(), serverWorld.getBlockState(hitResult.getBlockPos()));
					}
				}
				return ActionResult.PASS;
			});
			ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
				if (entity.getWorld() instanceof ServerWorld serverWorld) {
					BuildplateDimensionManager manager = activeInstance;
					if (manager == null) {
						return;
					}
					AdventureRuntime runtime = manager.getAdventureRuntime(serverWorld);
					if (runtime != null) {
						runtime.onEntityKilled(entity);
					}
					if (!(entity instanceof ServerPlayerEntity)) {
						Entity attacker = damageSource.getAttacker();
						if (!(attacker instanceof ServerPlayerEntity)) {
							attacker = entity.getPrimeAdversary();
						}
						if (attacker instanceof ServerPlayerEntity killer) {
							PlayerSessionStatsTracker.recordMobKilled(killer);
							if (runtime != null) {
								String killerPlayerId = ((EarthPlayer) killer).getEarthPlayerId();
								String worldPath = serverWorld.getRegistryKey().getValue().getPath();
								if (killerPlayerId != null && !killerPlayerId.isEmpty() && worldPath.startsWith("buildplate_")) {
									String instanceId = worldPath.substring("buildplate_".length());
									String entityId = Registries.ENTITY_TYPE.getId(entity.getType()).toString();
									EventBusHelper helper = manager.eventBusHelper;
									CompletableFuture.runAsync(() -> {
										try {
											helper.doRequestSync(CENTRAL_QUEUE, "adventureMobKilled",
													new AdventureMobKilledRequest(instanceId, killerPlayerId, entityId));
										} catch (Exception exception) {
											Main.LOGGER.warn("Failed to report adventure mob kill {} for instance {}", entityId, instanceId, exception);
										}
									});
								}
							}
						}
					}
				}
			});
		}
		this.requestHandler = this.eventBusHelper.addRequestHandler(new RequestListener() {
			@Override
			public MessagePayload request(@NotNull RequestEvent request) {
				Gson gson = new Gson();
				switch (request.type()) {
					case "createDimension" -> {
						CreateDimensionRequest createReq;
						try {
							String json = ((MessagePayload.StringPayload) request.data()).data();
							createReq = gson.fromJson(json, CreateDimensionRequest.class);
						} catch (Exception e) {
							Main.LOGGER.error("Failed to parse createDimension request", e);
							return null;
						}

						boolean success = handleCreateDimension(createReq);
						return new MessagePayload.StringPayload(gson.toJson(success));
					}
					case "unloadDimension" -> {
						UnloadDimensionRequest unloadReq;
						try {
							String json = ((MessagePayload.StringPayload) request.data()).data();
							unloadReq = gson.fromJson(json, UnloadDimensionRequest.class);
						} catch (Exception e) {
							Main.LOGGER.error("Failed to parse unloadDimension request", e);
							return null;
						}

						boolean success = handleUnloadDimension(unloadReq);
						return new MessagePayload.StringPayload(gson.toJson(success));
					}
					default -> {
						return null;
					}
				}
			}

			@Override
			public void error() {
				Main.LOGGER.error("EventBus RequestListener error occurred");
			}
		});
		Main.LOGGER.info("BuildplateDimensionManager initialized and listening for dimension requests");
	}

	private static final Pattern ALLOWED_WORLD_ENTRY_PATTERN = Pattern.compile("^(region|entities)/r\\.-?\\d+\\.-?\\d+\\.mca$");
	private static final int MAX_WORLD_ZIP_ENTRIES = 128;
	private static final long MAX_WORLD_ZIP_EXTRACTED_BYTES = 64L * 1024L * 1024L;

	public boolean handleCreateDimension(@NotNull CreateDimensionRequest request) {
		String instanceId = request.instanceId();
		try {
			UUID.fromString(instanceId);
		} catch (IllegalArgumentException | NullPointerException exception) {
			Main.LOGGER.error("Rejecting createDimension with invalid instanceId '{}'", instanceId);
			return false;
		}

		Main.LOGGER.info("Creating dimension for buildplate instance: {}", instanceId);
		try {
			File worldDir = this.server.getSavePath(WorldSavePath.ROOT).toFile();
			File dimDir = new File(worldDir, "dimensions/solace/buildplate_" + instanceId);
			File regionDir = new File(dimDir, "region");
			File entitiesDir = new File(dimDir, "entities");
			regionDir.mkdirs();
			entitiesDir.mkdirs();

			if (request.serverDataBase64() != null && !request.serverDataBase64().isEmpty()) {
				byte[] serverData = Base64.getDecoder().decode(request.serverDataBase64());
				extractWorldZipSafely(serverData, dimDir, MAX_WORLD_ZIP_EXTRACTED_BYTES, MAX_WORLD_ZIP_ENTRIES);
			}

			CompletableFuture<RuntimeWorldHandle> future = new CompletableFuture<>();
			this.server.submit(() -> {
				try {
					RuntimeWorldConfig config = new RuntimeWorldConfig()
							.setGenerator(new VoidChunkGenerator(this.server))
							.setDimensionType(DimensionTypes.OVERWORLD)
							.setDifficulty(Difficulty.NORMAL)
							.setShouldTickTime(false)
							.setTimeOfDay(request.night() ? 18000L : 6000L)
							.setMirrorOverworldGameRules(true)
							.setGameRule(GameRules.DO_DAYLIGHT_CYCLE, false)
							.setGameRule(GameRules.DO_WEATHER_CYCLE, false)
							.setGameRule(GameRules.DO_MOB_SPAWNING, false)
							.setGameRule(GameRules.KEEP_INVENTORY, true)
							.setFlat(true);

					Identifier worldId = Identifier.of("solace", "buildplate_" + request.instanceId());
					RuntimeWorldHandle handle = Fantasy.get(this.server).getOrOpenPersistentWorld(worldId, config);
					future.complete(handle);
				} catch (Exception e) {
					future.completeExceptionally(e);
				}
			});

			RuntimeWorldHandle handle = future.get();
			AdventureRuntime adventureRuntime = null;
			if (request.adventureConfig() != null) {
				adventureRuntime = new AdventureRuntime(
						request.instanceId(),
						handle.asWorld(),
						request.adventureConfig().adventureLogicJson(),
						request.adventureConfig().shutdownTimeEpochMs());
			}
			this.dimensions.put(request.instanceId(), new DimensionContext(
					request.instanceId(),
					handle,
					request.survival(),
					request.night(),
					request.saveEnabled(),
					request.inventoryType(),
					adventureRuntime));

			Main.LOGGER.info("Dimension solace:buildplate_{} created successfully", request.instanceId());
			return true;
		} catch (Exception e) {
			Main.LOGGER.error("Failed to create dimension for instance " + request.instanceId(), e);
			return false;
		}
	}

	public boolean handleUnloadDimension(@NotNull UnloadDimensionRequest request) {
		Main.LOGGER.info("Unloading dimension for buildplate instance: {}, save={}", request.instanceId(),
				request.save());
		DimensionContext context = this.dimensions.get(request.instanceId());
		if (context == null) {
			Main.LOGGER.warn("Dimension for instance {} not found to unload", request.instanceId());
			return false;
		}

		// Disconnect any players still inside this dimension before deleting it
		CompletableFuture<List<java.util.UUID>> disconnectFuture = new CompletableFuture<>();
		this.server.submit(() -> {
			try {
				List<java.util.UUID> disconnectedIds = new ArrayList<>();
				ServerWorld world = context.handle().asWorld();
				if (world != null) {
					for (ServerPlayerEntity player : new ArrayList<>(world.getPlayers())) {
						disconnectedIds.add(player.getUuid());
						player.networkHandler.disconnect(Text.literal("Adventure expired"));
					}
				}
				disconnectFuture.complete(disconnectedIds);
			} catch (Exception e) {
				disconnectFuture.completeExceptionally(e);
			}
		});

		try {
			List<java.util.UUID> disconnectedIds = disconnectFuture.get();
			if (!disconnectedIds.isEmpty()) {
				long deadline = System.currentTimeMillis() + 2000L;
				while (System.currentTimeMillis() < deadline) {
					boolean anyOnline = false;
					for (java.util.UUID uuid : disconnectedIds) {
						if (this.server.getPlayerManager().getPlayer(uuid) != null) {
							anyOnline = true;
							break;
						}
					}
					if (!anyOnline) {
						break;
					}
					Thread.sleep(50L);
				}
				// Give Fountain-bridge a brief window to finish its onPlayerDisconnected RPC before ApiServer removes the instance.
				Thread.sleep(500L);
			}
		} catch (Exception e) {
			Main.LOGGER.warn("Error while disconnecting players before unloading instance " + request.instanceId(), e);
		}

		PlayerSessionStatsTracker.flushInstance(request.instanceId(), this.eventBusHelper);

		if (request.save() && context.saveEnabled()) {
			saveBuildplate(request.instanceId());
		}

		CompletableFuture<Void> deleteFuture = new CompletableFuture<>();
		this.server.submit(() -> {
			try {
				context.handle().delete();
				this.dimensions.remove(request.instanceId());
				deleteFuture.complete(null);
			} catch (Exception e) {
				deleteFuture.completeExceptionally(e);
			}
		});

		try {
			deleteFuture.get();
		} catch (Exception e) {
			Main.LOGGER.error("Failed to delete dimension for instance " + request.instanceId(), e);
		}

		return true;
	}

	public boolean saveBuildplate(@NotNull String instanceId) {
		DimensionContext context = this.dimensions.get(instanceId);
		if (context == null) {
			return false;
		}

		ServerWorld serverWorld = context.handle().asWorld();
		if (serverWorld == null) {
			return false;
		}

		CompletableFuture<Void> saveFuture = new CompletableFuture<>();
		this.server.submit(() -> {
			try {
				serverWorld.save(null, true, false);
				serverWorld.getChunkManager().threadedAnvilChunkStorage.completeAll();
				((MinecraftServerMixin.ServerWorldAccessor) serverWorld).getEntityManager().flush();
				saveFuture.complete(null);
			} catch (Exception e) {
				saveFuture.completeExceptionally(e);
			}
		});

		try {
			saveFuture.get();
		} catch (Exception exception) {
			Main.LOGGER.error("Failed to flush server world for instance " + instanceId, exception);
			return false;
		}

		File worldDir = this.server.getSavePath(WorldSavePath.ROOT).toFile();
		File dimDir = new File(worldDir, "dimensions/solace/buildplate_" + instanceId);

		byte[] data;
		try (ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
				ZipOutputStream zipOutputStream = new ZipOutputStream(byteArrayOutputStream)) {
			for (String dirName : new String[] { "region", "entities" }) {
				File dir = new File(dimDir, dirName);
				for (String regionName : new String[] { "r.0.0.mca", "r.0.-1.mca", "r.-1.0.mca", "r.-1.-1.mca" }) {
					File file = new File(dir, regionName);
					if (!file.exists()) {
						continue;
					}
					ZipEntry zipEntry = new ZipEntry(dirName + "/" + regionName);
					zipEntry.setMethod(ZipEntry.DEFLATED);
					zipOutputStream.putNextEntry(zipEntry);
					try (FileInputStream fileInputStream = new FileInputStream(file)) {
						fileInputStream.transferTo(zipOutputStream);
					}
					zipOutputStream.closeEntry();
				}
			}
			zipOutputStream.finish();
			data = byteArrayOutputStream.toByteArray();
		} catch (IOException exception) {
			Main.LOGGER.error("Could not get saved world data for instance " + instanceId, exception);
			return false;
		}

		Main.LOGGER.info("Sending saved world data for instance {}", instanceId);
		try {
			this.eventBusHelper.doRequestSync(CENTRAL_QUEUE, "saved", new RequestWithInstanceId<>(instanceId,
					new WorldSavedMessage(Base64.getEncoder().encodeToString(data))));
			Main.LOGGER.info("World data saved successfully for instance {}", instanceId);
			return true;
		} catch (Exception exception) {
			Main.LOGGER.error("Failed to send saved world data for instance " + instanceId, exception);
			return false;
		}
	}

	@Nullable
	public DimensionContext getDimension(@NotNull String instanceId) {
		return this.dimensions.get(instanceId);
	}

	@Nullable
	public DimensionContext getDimension(@NotNull ServerWorld world) {
		String path = world.getRegistryKey().getValue().getPath();
		if (!path.startsWith("buildplate_")) {
			return null;
		}
		return this.dimensions.get(path.substring("buildplate_".length()));
	}

	@Nullable
	public AdventureRuntime getAdventureRuntime(@NotNull ServerWorld world) {
		String path = world.getRegistryKey().getValue().getPath();
		if (!path.startsWith("buildplate_")) {
			return null;
		}
		DimensionContext ctx = this.dimensions.get(path.substring("buildplate_".length()));
		return ctx != null ? ctx.adventureRuntime() : null;
	}

	static void extractWorldZipSafely(byte[] serverData, File dimDir, long maxExtractedBytes, int maxEntries) throws IOException {
		String canonicalBase = dimDir.getCanonicalPath();
		String canonicalBaseWithSep = canonicalBase.endsWith(File.separator) ? canonicalBase : canonicalBase + File.separator;
		long totalBytes = 0L;
		int entryCount = 0;
		byte[] buffer = new byte[8192];

		try (ZipInputStream zipIn = new ZipInputStream(new ByteArrayInputStream(serverData))) {
			ZipEntry entry;
			while ((entry = zipIn.getNextEntry()) != null) {
				entryCount++;
				if (entryCount > maxEntries) {
					throw new IOException("World archive exceeds maximum entry count");
				}
				if (entry.isDirectory()) {
					zipIn.closeEntry();
					continue;
				}
				String normalizedName = entry.getName().replace('\\', '/');
				if (!ALLOWED_WORLD_ENTRY_PATTERN.matcher(normalizedName).matches()) {
					zipIn.closeEntry();
					continue;
				}
				File targetFile = new File(dimDir, normalizedName);
				if (!targetFile.getCanonicalPath().startsWith(canonicalBaseWithSep)) {
					throw new IOException("Zip entry resolves outside dimension directory: " + entry.getName());
				}
				File parent = targetFile.getParentFile();
				if (parent != null) {
					parent.mkdirs();
				}
				try (FileOutputStream outputStream = new FileOutputStream(targetFile)) {
					int bytesRead;
					while ((bytesRead = zipIn.read(buffer)) != -1) {
						totalBytes += bytesRead;
						if (totalBytes > maxExtractedBytes) {
							throw new IOException("World archive exceeds maximum uncompressed size");
						}
						outputStream.write(buffer, 0, bytesRead);
					}
				}
				zipIn.closeEntry();
			}
		}
	}

	public void close() {
		PlayerSessionStatsTracker.flushAllSync(this.eventBusHelper);
		if (activeInstance == this) {
			activeInstance = null;
		}
		if (this.requestHandler != null) {
			this.requestHandler.close();
		}
	}
}
