package earthrestored.solace.fabric.adventure;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record GuestJoinResponsePayload(String guestPlayerId, boolean allowed) implements CustomPayload {
	public static final Identifier CHANNEL = new Identifier("solace", "guest_join_response");
	public static final CustomPayload.Id<GuestJoinResponsePayload> ID = new CustomPayload.Id<>(CHANNEL);

	public static final PacketCodec<RegistryByteBuf, GuestJoinResponsePayload> CODEC = PacketCodec.ofStatic(
			(buf, payload) -> {
				buf.writeString(payload.guestPlayerId() != null ? payload.guestPlayerId() : "");
				buf.writeBoolean(payload.allowed());
			},
			buf -> new GuestJoinResponsePayload(buf.readString(), buf.readBoolean()));

	private static boolean registered = false;

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		PayloadTypeRegistry.playC2S().register(ID, CODEC);
	}

	@Override
	public CustomPayload.Id<? extends CustomPayload> getId() {
		return ID;
	}
}
