package earthrestored.solace.fabric.playerid.mixins;

import net.minecraft.network.ClientConnection;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.SolacePlayerJoinHandler;
import earthrestored.solace.fabric.eventbus.EventBusMinecraftServer;
import earthrestored.solace.fabric.playerid.EarthPlayer;
import earthrestored.solace.fabric.playerid.SetEarthPlayer;
import earthrestored.solace.buildplate.connector.model.FindPlayerIdRequest;

@Mixin(PlayerManager.class)
public class PlayerManagerMixin
{
	@Inject(method = "onPlayerConnect(Lnet/minecraft/network/ClientConnection;Lnet/minecraft/server/network/ServerPlayerEntity;Lnet/minecraft/server/network/ConnectedClientData;)V", at = @At(value = "TAIL"))
	private void onPlayerConnect(ClientConnection clientConnection, ServerPlayerEntity serverPlayerEntity, ConnectedClientData connectedClientData, CallbackInfo callbackInfo)
	{
		FindPlayerIdRequest findPlayerIdRequest = new FindPlayerIdRequest(serverPlayerEntity.getGameProfile().getId().toString(), serverPlayerEntity.getGameProfile().getName());
		String earthPlayerId = ((EventBusMinecraftServer) serverPlayerEntity.server).getEventBusHelper().doRequestResponseSync("findPlayer", findPlayerIdRequest, String.class);
		((SetEarthPlayer) serverPlayerEntity).setEarthPlayerId(earthPlayerId);

		if (earthPlayerId != null)
		{
			Main.LOGGER.info("Player {} {} is Solace player {}", serverPlayerEntity.getName().getString(), serverPlayerEntity.getGameProfile().getId().toString(), earthPlayerId);
			SolacePlayerJoinHandler.handleJoin(serverPlayerEntity);
		}
		else
		{
			Main.LOGGER.warn("Solace player ID not found for {} {}", serverPlayerEntity.getName().getString(), serverPlayerEntity.getGameProfile().getId().toString());
		}
	}
}