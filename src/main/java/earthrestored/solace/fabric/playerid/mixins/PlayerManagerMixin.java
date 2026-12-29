package earthrestored.solace.fabric.playerid.mixins;

import net.minecraft.network.ClientConnection;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.world.GameMode;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.SolacePlayerJoinHandler;
import earthrestored.solace.fabric.eventbus.EventBusMinecraftServer;
import earthrestored.solace.fabric.playerid.EarthPlayer;
import earthrestored.solace.fabric.playerid.SetEarthPlayer;
import earthrestored.solace.buildplate.connector.model.FindPlayerIdRequest;
import earthrestored.solace.buildplate.connector.model.PlayerInstanceInfoResponse;

@Mixin(PlayerManager.class)
public class PlayerManagerMixin {
	@Inject(method = "onPlayerConnect(Lnet/minecraft/network/ClientConnection;Lnet/minecraft/server/network/ServerPlayerEntity;Lnet/minecraft/server/network/ConnectedClientData;)V", at = @At(value = "HEAD"), cancellable = true)
	private void onPlayerConnectHead(ClientConnection clientConnection, ServerPlayerEntity serverPlayerEntity, ConnectedClientData connectedClientData, CallbackInfo callbackInfo) {
		FindPlayerIdRequest findPlayerIdRequest = new FindPlayerIdRequest(
				serverPlayerEntity.getGameProfile().getId().toString(), serverPlayerEntity.getGameProfile().getName());
		PlayerInstanceInfoResponse playerInstanceInfoResponse = ((EventBusMinecraftServer) serverPlayerEntity.server)
				.getEventBusHelper().doRequestResponseSync("buildplates", "findPlayerInstance", findPlayerIdRequest,
						PlayerInstanceInfoResponse.class);

		if (playerInstanceInfoResponse == null) {
			Main.LOGGER.warn("Rejecting player {} {}: no active Solace instance found",
					serverPlayerEntity.getName().getString(), serverPlayerEntity.getGameProfile().getId().toString());
			clientConnection.disconnect(Text.literal("No active buildplate instance found"));
			callbackInfo.cancel();
			return;
		}

		RegistryKey<World> dimensionKey = RegistryKey.of(RegistryKeys.WORLD,
				Identifier.of("solace", "buildplate_" + playerInstanceInfoResponse.instanceId()));
		if (serverPlayerEntity.server.getWorld(dimensionKey) == null) {
			Main.LOGGER.error("Rejecting player {}: target dimension {} not found",
					serverPlayerEntity.getName().getString(), dimensionKey.getValue());
			clientConnection.disconnect(Text.literal("Target buildplate dimension not found"));
			callbackInfo.cancel();
			return;
		}

		String earthPlayerId = serverPlayerEntity.getGameProfile().getName();
		((SetEarthPlayer) serverPlayerEntity).setEarthPlayerId(earthPlayerId);
		((SetEarthPlayer) serverPlayerEntity).setPlayerInstanceInfo(playerInstanceInfoResponse);
		serverPlayerEntity.refreshPositionAndAngles(0.0, 69.0, 0.0, 0.0f, 0.0f);
	}

	@Redirect(method = "onPlayerConnect(Lnet/minecraft/network/ClientConnection;Lnet/minecraft/server/network/ServerPlayerEntity;Lnet/minecraft/server/network/ConnectedClientData;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;getWorld(Lnet/minecraft/registry/RegistryKey;)Lnet/minecraft/server/world/ServerWorld;"))
	private ServerWorld redirectGetWorld(MinecraftServer server, RegistryKey<World> registryKey,
			ClientConnection clientConnection, ServerPlayerEntity serverPlayerEntity,
			ConnectedClientData connectedClientData) {
		PlayerInstanceInfoResponse instanceInfo = ((EarthPlayer) serverPlayerEntity).getPlayerInstanceInfo();
		if (instanceInfo != null) {
			RegistryKey<World> dimensionKey = RegistryKey.of(RegistryKeys.WORLD,
					Identifier.of("solace", "buildplate_" + instanceInfo.instanceId()));
			ServerWorld targetWorld = server.getWorld(dimensionKey);
			if (targetWorld != null) {
				Main.LOGGER.info("Directly assigned player {} to buildplate dimension {}",
						serverPlayerEntity.getName().getString(), dimensionKey.getValue());
				return targetWorld;
			}
			Main.LOGGER.error("Target dimension {} not found for player {}", dimensionKey.getValue(),
					serverPlayerEntity.getName().getString());
		}
		return server.getWorld(registryKey);
	}

	@Inject(method = "onPlayerConnect(Lnet/minecraft/network/ClientConnection;Lnet/minecraft/server/network/ServerPlayerEntity;Lnet/minecraft/server/network/ConnectedClientData;)V", at = @At(value = "TAIL"))
	private void onPlayerConnectTail(ClientConnection clientConnection, ServerPlayerEntity serverPlayerEntity,
			ConnectedClientData connectedClientData, CallbackInfo callbackInfo) {
		PlayerInstanceInfoResponse playerInstanceInfoResponse = ((EarthPlayer) serverPlayerEntity)
				.getPlayerInstanceInfo();
		if (playerInstanceInfoResponse != null) {
			serverPlayerEntity
					.changeGameMode(playerInstanceInfoResponse.survival() ? GameMode.SURVIVAL : GameMode.CREATIVE);
			Main.LOGGER.info("Player {} {} joined instance {}", serverPlayerEntity.getName().getString(),
					serverPlayerEntity.getGameProfile().getId().toString(), playerInstanceInfoResponse.instanceId());
			SolacePlayerJoinHandler.handleJoin(serverPlayerEntity);
		}
	}
}