package earthrestored.solace.fabric.boosts;

import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.util.Identifier;

import org.jetbrains.annotations.NotNull;

public class BoostStatusEffects {
	// I am aware that some of these are near-duplicates of effects that already
	// exist in vanilla Minecraft, however this is an easier way for us to apply our
	// own modifier strengths (which don't match the strengths available in vanilla
	// and would otherwise require overriding vanilla anyway)
	public static final RegistryEntry.Reference<StatusEffect> ADVENTURE_XP = Registry.registerReference(
			Registries.STATUS_EFFECT,
			Identifier.of("solace", "adventure_xp"),
			new BoostStatusEffect()); // TODO

	public static final RegistryEntry.Reference<StatusEffect> DEFENSE = Registry.registerReference(
			Registries.STATUS_EFFECT,
			Identifier.of("solace", "defense"),
			new BoostStatusEffect());

	public static final RegistryEntry.Reference<StatusEffect> EATING = Registry.registerReference(
			Registries.STATUS_EFFECT,
			Identifier.of("solace", "eating"),
			new BoostStatusEffect());

	public static final RegistryEntry.Reference<StatusEffect> HEALTH = Registry.registerReference(
			Registries.STATUS_EFFECT,
			Identifier.of("solace", "health"),
			new BoostStatusEffect().addAttributeModifier(EntityAttributes.GENERIC_MAX_HEALTH,
					"605079D4-5315-4FFE-8C3F-5174D4A47CC3", 0.1,
					EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE));

	public static final RegistryEntry.Reference<StatusEffect> MINING_SPEED = Registry.registerReference(
			Registries.STATUS_EFFECT,
			Identifier.of("solace", "mining_speed"),
			new BoostStatusEffect());

	public static final RegistryEntry.Reference<StatusEffect> STRENGTH = Registry.registerReference(
			Registries.STATUS_EFFECT,
			Identifier.of("solace", "strength"),
			new BoostStatusEffect().addAttributeModifier(EntityAttributes.GENERIC_MAX_HEALTH,
					"EE3B2C55-D31A-4C03-82A5-346B69F2096B", 0.25,
					EntityAttributeModifier.Operation.ADD_MULTIPLIED_BASE));

	@NotNull
	private static StatusEffect register(@NotNull String id, @NotNull StatusEffect statusEffect) {
		return Registry.register(Registries.STATUS_EFFECT, Identifier.of("solace", id), statusEffect);
	}

	public static void init() {
		// empty
	}
}