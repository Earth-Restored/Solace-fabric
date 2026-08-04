package earthrestored.solace.fabric.boosts;

import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectCategory;

public class BoostStatusEffect extends StatusEffect
{
	public BoostStatusEffect()
	{
		super(StatusEffectCategory.BENEFICIAL, 0);
	}
}