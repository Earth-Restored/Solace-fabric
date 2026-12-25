package earthrestored.solace.fabric.adventure;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public record MultiplayerUpdatePayload(boolean multiplePlayersOnline, long ownerRuntimeId) implements CustomPayload {
	public static final Identifier CHANNEL = new Identifier("solace", "multiplayer_update");
	public static final CustomPayload.Id<MultiplayerUpdatePayload> ID = new CustomPayload.Id<>(CHANNEL);

	public static final PacketCodec<RegistryByteBuf, MultiplayerUpdatePayload> CODEC = PacketCodec.ofStatic(
			(buf, payload) -> {
				buf.writeBoolean(payload.multiplePlayersOnline());
				if (payload.multiplePlayersOnline()) {
					buf.writeLong(payload.ownerRuntimeId());
				}
			},
			buf -> {
				boolean multiple = buf.readBoolean();
				long ownerId = multiple ? buf.readLong() : 0L;
				return new MultiplayerUpdatePayload(multiple, ownerId);
			});

	private static boolean registered = false;

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		PayloadTypeRegistry.playS2C().register(ID, CODEC);
	}

	public static void broadcastForWorld(@NotNull ServerWorld world, @org.jetbrains.annotations.Nullable ServerPlayerEntity excludedPlayer) {
		List<ServerPlayerEntity> remaining = world.getPlayers().stream()
				.filter(p -> p != excludedPlayer)
				.toList();
		if (remaining.isEmpty()) {
			return;
		}
		boolean multiple = remaining.size() > 1;
		long ownerRuntimeId = remaining.get(0).getId();
		MultiplayerUpdatePayload payload = new MultiplayerUpdatePayload(multiple, ownerRuntimeId);
		for (ServerPlayerEntity player : remaining) {
			ServerPlayNetworking.send(player, payload);
		}
	}

	@Override
	public CustomPayload.Id<? extends CustomPayload> getId() {
		return ID;
	}
}
