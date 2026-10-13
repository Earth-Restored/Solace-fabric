package earthrestored.solace.fabric.playerid;

import org.jetbrains.annotations.Nullable;

import earthrestored.solace.buildplate.connector.model.PlayerInstanceInfoResponse;

// fucking hate fucking head-in-arse Fabric devs
public interface SetEarthPlayer {
	void setEarthPlayerId(@Nullable String playerId);

	void setPlayerInstanceInfo(@Nullable PlayerInstanceInfoResponse response);
}