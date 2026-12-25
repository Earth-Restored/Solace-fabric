package earthrestored.solace.fabric.adventure;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.NotNull;

public record GuestJoinRequestPayload(String guestPlayerId, String guestName) implements CustomPayload {
	public static final Identifier CHANNEL = new Identifier("solace", "guest_join_request");
	public static final CustomPayload.Id<GuestJoinRequestPayload> ID = new CustomPayload.Id<>(CHANNEL);

	public static final PacketCodec<RegistryByteBuf, GuestJoinRequestPayload> CODEC = PacketCodec.ofStatic(
			(buf, payload) -> {
				buf.writeString(payload.guestPlayerId() != null ? payload.guestPlayerId() : "");
				buf.writeString(payload.guestName() != null ? payload.guestName() : "");
			},
			buf -> new GuestJoinRequestPayload(buf.readString(), buf.readString()));

	private static boolean registered = false;

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		PayloadTypeRegistry.playS2C().register(ID, CODEC);
	}

	public static void send(@NotNull ServerPlayerEntity host, @NotNull String guestPlayerId, @NotNull String guestName) {
		ServerPlayNetworking.send(host, new GuestJoinRequestPayload(guestPlayerId, guestName));
	}

	@Override
	public CustomPayload.Id<? extends CustomPayload> getId() {
		return ID;
	}
}
