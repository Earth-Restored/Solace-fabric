package earthrestored.solace.fabric.adventure;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.Identifier;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public record BannerMessagePayload(
		String message,
		List<String> parameters,
		List<Integer> uiStates,
		int bannerType,
		int bannerPriority,
		int bannerStyle,
		float durationSeconds) implements CustomPayload {
	public static final Identifier CHANNEL = new Identifier("solace", "banner_message");
	public static final CustomPayload.Id<BannerMessagePayload> ID = new CustomPayload.Id<>(CHANNEL);

	public static final PacketCodec<RegistryByteBuf, BannerMessagePayload> CODEC = PacketCodec.ofStatic(
			(buf, payload) -> {
				buf.writeString(payload.message() != null ? payload.message() : "");
				List<String> params = payload.parameters() != null ? payload.parameters() : Collections.emptyList();
				buf.writeVarInt(params.size());
				for (String p : params) {
					buf.writeString(p != null ? p : "");
				}
				List<Integer> uiStates = payload.uiStates() != null ? payload.uiStates() : Collections.emptyList();
				buf.writeVarInt(uiStates.size());
				for (int s : uiStates) {
					buf.writeInt(s);
				}
				buf.writeInt(payload.bannerType());
				buf.writeInt(payload.bannerPriority());
				buf.writeInt(payload.bannerStyle());
				buf.writeFloat(payload.durationSeconds());
			},
			buf -> {
				String message = buf.readString();
				int paramCount = buf.readVarInt();
				List<String> params = new ArrayList<>(paramCount);
				for (int i = 0; i < paramCount; i++) {
					params.add(buf.readString());
				}
				int uiStateCount = buf.readVarInt();
				List<Integer> uiStates = new ArrayList<>(uiStateCount);
				for (int i = 0; i < uiStateCount; i++) {
					uiStates.add(buf.readInt());
				}
				int bannerType = buf.readInt();
				int bannerPriority = buf.readInt();
				int bannerStyle = buf.readInt();
				float durationSeconds = buf.readFloat();
				return new BannerMessagePayload(message, params, uiStates, bannerType, bannerPriority, bannerStyle, durationSeconds);
			});

	private static boolean registered = false;

	public static void register() {
		if (registered) {
			return;
		}
		registered = true;
		PayloadTypeRegistry.playS2C().register(ID, CODEC);
	}

	public static void send(@NotNull ServerPlayerEntity player, @NotNull BannerMessagePayload payload) {
		ServerPlayNetworking.send(player, payload);
	}

	@Override
	public CustomPayload.Id<? extends CustomPayload> getId() {
		return ID;
	}
}
