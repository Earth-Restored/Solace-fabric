package earthrestored.solace.fabric.playerid.mixins;

import net.minecraft.server.network.ServerPlayerEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;

import earthrestored.solace.fabric.playerid.EarthPlayer;
import earthrestored.solace.fabric.playerid.SetEarthPlayer;
import earthrestored.solace.buildplate.connector.model.PlayerInstanceInfoResponse;

@Mixin(ServerPlayerEntity.class)
public class ServerPlayerEntityMixin implements EarthPlayer, SetEarthPlayer {
	private String earthPlayerId = null;
	private PlayerInstanceInfoResponse playerInstanceInfo = null;

	@Override
	@Nullable
	public String getEarthPlayerId() {
		return this.earthPlayerId;
	}

	@Override
	public void setEarthPlayerId(@Nullable String playerId) {
		this.earthPlayerId = playerId;
	}

	@Override
	@Nullable
	public PlayerInstanceInfoResponse getPlayerInstanceInfo() {
		return this.playerInstanceInfo;
	}

	@Override
	public void setPlayerInstanceInfo(@Nullable PlayerInstanceInfoResponse response) {
		this.playerInstanceInfo = response;
	}
}