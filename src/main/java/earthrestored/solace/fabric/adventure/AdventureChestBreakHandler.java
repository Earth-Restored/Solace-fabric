package earthrestored.solace.fabric.adventure;

import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;
import earthrestored.solace.fabric.eventbus.EventBusHelper;
import earthrestored.solace.fabric.playerid.EarthPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AdventureChestBreakHandler {
	public static final Identifier ITEM_AWARDED_CHANNEL = new Identifier("solace", "item_awarded");
	private static boolean registered = false;

	public record ItemAwardedEntry(int rewardType, int amount, UUID itemUuid) {
	}

	public record ItemAwardedPayload(String title, String iconPath, String soundEvent, List<ItemAwardedEntry> entries) implements CustomPayload {
		public static final CustomPayload.Id<ItemAwardedPayload> ID = new CustomPayload.Id<>(ITEM_AWARDED_CHANNEL);

		public static final PacketCodec<RegistryByteBuf, ItemAwardedPayload> CODEC = PacketCodec.ofStatic(
				(buf, payload) -> {
					buf.writeString(payload.title());
					buf.writeString(payload.iconPath());
					buf.writeString(payload.soundEvent());
					buf.writeVarInt(payload.entries().size());
					for (ItemAwardedEntry entry : payload.entries()) {
						buf.writeVarInt(entry.rewardType());
						buf.writeInt(entry.amount());
						buf.writeLong(entry.itemUuid().getMostSignificantBits());
						buf.writeLong(entry.itemUuid().getLeastSignificantBits());
					}
				},
				buf -> {
					String title = buf.readString();
					String iconPath = buf.readString();
					String soundEvent = buf.readString();
					int count = buf.readVarInt();
					List<ItemAwardedEntry> entries = new ArrayList<>(count);
					for (int i = 0; i < count; i++) {
						int rewardType = buf.readVarInt();
						int amount = buf.readInt();
						UUID uuid = new UUID(buf.readLong(), buf.readLong());
						entries.add(new ItemAwardedEntry(rewardType, amount, uuid));
					}
					return new ItemAwardedPayload(title, iconPath, soundEvent, entries);
				});

		@Override
		public CustomPayload.Id<? extends CustomPayload> getId() {
			return ID;
		}
	}

	private record AdventureChestOpenedRequest(
			String instanceId,
			String breakerPlayerId,
			String[] participantPlayerIds,
			@Nullable String chestRarity) {
	}

	private record ChestRewardItem(String itemUuid, int count) {
	}

	private record AdventureChestPlayerReward(int xp, int rubies, ChestRewardItem[] items) {
	}

	private record AdventureChestOpenedResponse(
			boolean accepted,
			String chestRarity,
			Map<String, AdventureChestPlayerReward> playerRewards) {
	}

	private AdventureChestBreakHandler() {
	}

	public static void register(@NotNull BuildplateDimensionManager dimensionManager, @NotNull EventBusHelper eventBusHelper) {
		if (registered) {
			return;
		}
		registered = true;

		PayloadTypeRegistry.playS2C().register(ItemAwardedPayload.ID, ItemAwardedPayload.CODEC);

		PlayerBlockBreakEvents.AFTER.register((world, player, pos, state, blockEntity) -> {
			if (!(world instanceof ServerWorld serverWorld) || !(player instanceof ServerPlayerEntity serverPlayer)) {
				return;
			}

			Identifier blockId = Registries.BLOCK.getId(state.getBlock());
			if (!"fountain".equals(blockId.getNamespace()) || !blockId.getPath().startsWith("adventure_chest")) {
				return;
			}

			String worldPath = serverWorld.getRegistryKey().getValue().getPath();
			if (!worldPath.startsWith("buildplate_")) {
				return;
			}
			String instanceId = worldPath.substring("buildplate_".length());
			String chestRarity = parseChestRarity(blockId.getPath());

			String breakerId = getEarthPlayerId(serverPlayer);
			if (breakerId == null) {
				return;
			}

			List<ServerPlayerEntity> worldPlayers = new ArrayList<>(serverWorld.getPlayers());
			List<String> participantIds = new ArrayList<>();
			for (ServerPlayerEntity p : worldPlayers) {
				String id = getEarthPlayerId(p);
				if (id != null) {
					participantIds.add(id);
				}
			}
			if (participantIds.isEmpty()) {
				participantIds.add(breakerId);
			}

			AdventureChestOpenedRequest req = new AdventureChestOpenedRequest(
					instanceId,
					breakerId,
					participantIds.toArray(new String[0]),
					chestRarity);

			AdventureChestOpenedResponse resp;
			try {
				resp = eventBusHelper.doRequestResponseSync(
						BuildplateDimensionManager.CENTRAL_QUEUE,
						"adventureChestOpened",
						req,
						AdventureChestOpenedResponse.class);
			} catch (Exception e) {
				Main.LOGGER.error("Failed to notify Solace of adventure chest open for instance {}", instanceId, e);
				return;
			}

			if (resp == null || !resp.accepted() || resp.playerRewards() == null) {
				return;
			}

			for (ServerPlayerEntity p : worldPlayers) {
				String id = getEarthPlayerId(p);
				if (id == null) {
					continue;
				}
				AdventureChestPlayerReward reward = resp.playerRewards().get(id);
				if (reward == null) {
					continue;
				}
				sendItemAwardedPayload(p, reward);
			}

			AdventureRuntime runtime = dimensionManager.getAdventureRuntime(serverWorld);
			if (runtime != null) {
				runtime.onChestOpened(chestRarity != null ? chestRarity : resp.chestRarity());
			}
		});
	}

	private static void sendItemAwardedPayload(@NotNull ServerPlayerEntity player, @NotNull AdventureChestPlayerReward reward) {
		List<ItemAwardedEntry> entries = new ArrayList<>();
		UUID zeroUuid = new UUID(0L, 0L);

		if (reward.rubies() > 0) {
			entries.add(new ItemAwardedEntry(0, reward.rubies(), zeroUuid));
		}
		if (reward.xp() > 0) {
			entries.add(new ItemAwardedEntry(1, reward.xp(), zeroUuid));
		}
		if (reward.items() != null) {
			for (ChestRewardItem item : reward.items()) {
				entries.add(new ItemAwardedEntry(2, item.count(), UUID.fromString(item.itemUuid())));
			}
		}

		ServerPlayNetworking.send(player, new ItemAwardedPayload("", "", "ui.toast.challenge_complete", entries));
	}

	@Nullable
	private static String parseChestRarity(@NotNull String path) {
		return switch (path) {
			case "adventure_chest_common" -> "COMMON";
			case "adventure_chest_uncommon" -> "UNCOMMON";
			case "adventure_chest_rare" -> "RARE";
			case "adventure_chest_epic" -> "EPIC";
			case "adventure_chest_legendary" -> "LEGENDARY";
			default -> null;
		};
	}

	@Nullable
	private static String getEarthPlayerId(@NotNull ServerPlayerEntity player) {
		if (player instanceof EarthPlayer earthPlayer) {
			return earthPlayer.getEarthPlayerId();
		}
		return null;
	}
}
