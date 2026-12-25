package earthrestored.solace.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import earthrestored.solace.fabric.adventure.AdventureCommands;
import earthrestored.solace.fabric.boosts.BoostStatusEffects;

public class Main implements ModInitializer, DedicatedServerModInitializer, ClientModInitializer {
	public static final Logger LOGGER = LoggerFactory.getLogger("solace");

	@Override
	public void onInitialize() {
		BoostStatusEffects.init();
		AdventureCommands.register();
	}

	@Override
	public void onInitializeServer() {
		// empty
	}

	@Override
	public void onInitializeClient() {
		// empty
	}
}