package earthrestored.solace.fabric.playerid;

import org.jetbrains.annotations.Nullable;

import earthrestored.solace.buildplate.connector.model.PlayerInstanceInfoResponse;

public interface EarthPlayer {
	@Nullable
	String getEarthPlayerId();

	@Nullable
	PlayerInstanceInfoResponse getPlayerInstanceInfo();
}