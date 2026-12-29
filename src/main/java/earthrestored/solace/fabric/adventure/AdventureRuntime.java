package earthrestored.solace.fabric.adventure;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleType;
import net.minecraft.registry.Registries;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec2f;
import net.minecraft.util.math.Vec3d;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import earthrestored.solace.fabric.Main;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

public final class AdventureRuntime {
	private static final int[] COUNTDOWN_SECONDS = { 60, 30, 10, 5, 4, 3, 2, 1 };
	private static final Set<String> ALLOWED_COMMANDS = Set.of("summon", "setblock", "fill", "particle", "playsound");

	private static final class TimerState {
		int remainingTicks;
		final int repeatTicks;

		TimerState(int delayTicks, int repeatTicks) {
			this.remainingTicks = Math.max(0, delayTicks);
			this.repeatTicks = repeatTicks;
		}
	}

	private final String instanceId;
	private final ServerWorld world;
	@Nullable
	private final AdventureLogicDefinition definition;
	private final BlockPos origin;
	@Nullable
	private final Long shutdownTimeEpochMs;

	private final Map<String, Boolean> flags = new HashMap<>();
	private final Map<String, Integer> counters = new HashMap<>();
	private final Set<String> firedOnceRules = new HashSet<>();
	private final Map<String, TimerState> timers = new HashMap<>();
	private final Set<Integer> sentCountdownWarnings = new HashSet<>();

	private boolean started = false;
	private boolean expired = false;
	private boolean executingActions = false;
	private long tickCounter = 0;

	public AdventureRuntime(
			@NotNull String instanceId,
			@NotNull ServerWorld world,
			@Nullable String adventureLogicJson,
			@Nullable Long shutdownTimeEpochMs) {
		this.instanceId = instanceId;
		this.world = world;
		this.shutdownTimeEpochMs = shutdownTimeEpochMs;

		AdventureLogicDefinition parsed = null;
		if (adventureLogicJson != null && !adventureLogicJson.isBlank()) {
			try {
				parsed = AdventureLogicDefinition.parse(adventureLogicJson);
				Main.LOGGER.info("Loaded adventure logic for instance {} ({} rules)",
						instanceId, parsed != null && parsed.rules != null ? parsed.rules.size() : 0);
			} catch (Exception e) {
				Main.LOGGER.error("Failed to parse adventure_logic.json for instance {}", instanceId, e);
			}
		}
		this.definition = parsed;

		if (parsed != null && parsed.origin != null && parsed.origin.length == 3) {
			this.origin = new BlockPos(parsed.origin[0], parsed.origin[1], parsed.origin[2]);
		} else {
			this.origin = BlockPos.ORIGIN;
		}
	}

	@NotNull
	public String getDebugSummary() {
		int ruleCount = this.definition != null && this.definition.rules != null ? this.definition.rules.size() : 0;
		long remainingSec = this.shutdownTimeEpochMs != null
				? Math.max(0L, (this.shutdownTimeEpochMs - System.currentTimeMillis()) / 1000L)
				: -1L;
		return String.format(Locale.ROOT,
				"Instance=%s rules=%d firedOnce=%s flags=%s counters=%s timers=%s remainingSec=%d",
				this.instanceId, ruleCount, this.firedOnceRules, this.flags, this.counters, this.timers.keySet(), remainingSec);
	}

	public boolean forceTriggerRule(@NotNull String ruleId, boolean checkConditions) {
		if (this.definition == null || this.definition.rules == null) {
			return false;
		}
		for (AdventureLogicDefinition.Rule rule : this.definition.rules) {
			if (ruleId.equals(rule.id)) {
				if (checkConditions && !this.checkConditions(rule.conditions)) {
					return false;
				}
				if (rule.actions != null) {
					for (AdventureLogicDefinition.Action action : rule.actions) {
						this.executeAction(action);
					}
				}
				if (rule.once) {
					this.firedOnceRules.add(ruleId);
				}
				return true;
			}
		}
		return false;
	}

	public void setFlag(@NotNull String name, boolean value) {
		this.flags.put(name, value);
	}

	public boolean getFlag(@NotNull String name) {
		return this.flags.getOrDefault(name, false);
	}

	public void setCounter(@NotNull String name, int value) {
		this.counters.put(name, value);
	}

	public int getCounter(@NotNull String name) {
		return this.counters.getOrDefault(name, 0);
	}

	public void startTimer(@NotNull String timerId, int delayTicks, int repeatTicks) {
		this.timers.put(timerId, new TimerState(delayTicks, repeatTicks));
	}

	public boolean hasTimer(@NotNull String timerId) {
		return this.timers.containsKey(timerId);
	}

	boolean evaluateConditionForTest(@Nullable AdventureLogicDefinition.Condition cond) {
		return this.evaluateCondition(cond);
	}

	void executeActionsForTest(@Nullable List<AdventureLogicDefinition.Action> actions) {
		if (actions != null) {
			for (AdventureLogicDefinition.Action action : actions) {
				this.executeAction(action);
			}
		}
	}

	public void tick() {
		this.tickCounter++;

		if (!this.started && !this.world.getPlayers().isEmpty()) {
			this.started = true;
			this.onStart();
		}

		this.tickShutdownCountdown();

		if (this.definition == null || this.definition.rules == null) {
			return;
		}

		// Tick named timers
		if (!this.timers.isEmpty()) {
			List<String> fired = new ArrayList<>();
			Iterator<Map.Entry<String, TimerState>> it = this.timers.entrySet().iterator();
			while (it.hasNext()) {
				Map.Entry<String, TimerState> entry = it.next();
				TimerState state = entry.getValue();
				state.remainingTicks--;
				if (state.remainingTicks <= 0) {
					fired.add(entry.getKey());
					if (state.repeatTicks > 0) {
						state.remainingTicks = state.repeatTicks;
					} else {
						it.remove();
					}
				}
			}
			for (String timerId : fired) {
				this.dispatchRules(rule -> "on_timer".equals(rule.trigger.type) && timerId.equals(rule.trigger.timerId));
			}
		}

		// Poll on_entity_in_region every 10 ticks
		if (this.tickCounter % 10 == 0) {
			this.dispatchRules(rule -> {
				if (!"on_entity_in_region".equals(rule.trigger.type) || rule.trigger.region == null) {
					return false;
				}
				return this.countMatchingEntities(rule.trigger.filter, rule.trigger.region) > 0;
			});
		}
	}

	private void tickShutdownCountdown() {
		if (this.shutdownTimeEpochMs == null || this.expired) {
			return;
		}
		long remainingMs = this.shutdownTimeEpochMs - System.currentTimeMillis();
		if (remainingMs <= 0) {
			this.expired = true;
			for (ServerPlayerEntity player : new ArrayList<>(this.world.getPlayers())) {
				player.networkHandler.disconnect(Text.literal("Adventure time expired"));
			}
			return;
		}

		long remainingSec = (remainingMs + 999L) / 1000L;
		for (int threshold : COUNTDOWN_SECONDS) {
			if (remainingSec <= threshold && !this.sentCountdownWarnings.contains(threshold)) {
				this.sentCountdownWarnings.add(threshold);
				if (remainingSec == threshold || threshold >= 10) {
					String msg = threshold >= 10
							? "Adventure ending in " + threshold + " seconds"
							: String.valueOf(threshold);
					BannerMessagePayload payload = new BannerMessagePayload(
							msg,
							Collections.emptyList(),
							Collections.emptyList(),
							5,
							1,
							0,
							threshold <= 5 ? 1.5f : 5.0f);
					Main.LOGGER.info("Sending adventure countdown banner '{}' to {} player(s) in instance {}",
							msg, this.world.getPlayers().size(), this.instanceId);
					for (ServerPlayerEntity player : this.world.getPlayers()) {
						BannerMessagePayload.send(player, payload);
					}
				}
			}
		}
	}

	public void onStart() {
		this.dispatchRules(rule -> "on_start".equals(rule.trigger.type));
	}

	public void onBlockBroken(@NotNull BlockPos pos, @NotNull BlockState state) {
		Identifier blockId = Registries.BLOCK.getId(state.getBlock());
		this.dispatchRules(rule -> "on_block_broken".equals(rule.trigger.type)
				&& this.matchesBlockTarget(rule.trigger.pos, rule.trigger.region, rule.trigger.block, pos, blockId));
	}

	public void onBlockPlaced(@NotNull BlockPos pos, @NotNull BlockState state) {
		if (this.executingActions) {
			return;
		}
		Identifier blockId = Registries.BLOCK.getId(state.getBlock());
		this.dispatchRules(rule -> "on_block_placed".equals(rule.trigger.type)
				&& this.matchesBlockTarget(rule.trigger.pos, rule.trigger.region, rule.trigger.block, pos, blockId));
	}

	public void onBlockStateChanged(@NotNull BlockPos pos, @Nullable BlockState oldState, @NotNull BlockState newState) {
		if (this.executingActions) {
			return;
		}
		Identifier oldId = oldState != null ? Registries.BLOCK.getId(oldState.getBlock()) : null;
		Identifier newId = Registries.BLOCK.getId(newState.getBlock());
		this.dispatchRules(rule -> {
			if (!"on_block_state_changed".equals(rule.trigger.type)) {
				return false;
			}
			if (!this.matchesPosOrRegion(rule.trigger.pos, rule.trigger.region, pos)) {
				return false;
			}
			if (rule.trigger.fromBlock != null && (oldId == null || !matchesId(oldId, rule.trigger.fromBlock))) {
				return false;
			}
			if (rule.trigger.toBlock != null && !matchesId(newId, rule.trigger.toBlock)) {
				return false;
			}
			if (rule.trigger.properties != null && !matchesProperties(newState, rule.trigger.properties)) {
				return false;
			}
			return true;
		});
	}

	public void onInteract(@NotNull BlockPos pos, @NotNull BlockState state) {
		Identifier blockId = Registries.BLOCK.getId(state.getBlock());
		this.dispatchRules(rule -> "on_interact".equals(rule.trigger.type)
				&& this.matchesBlockTarget(rule.trigger.pos, rule.trigger.region, rule.trigger.block, pos, blockId));
	}

	public void onEntityKilled(@NotNull Entity entity) {
		this.dispatchRules(rule -> {
			String type = rule.trigger.type;
			if ("on_mob_killed".equals(type)) {
				return this.matchesEntity(entity, rule.trigger.filter);
			}
			if ("on_all_mobs_killed".equals(type)) {
				if (rule.trigger.filter != null && !this.matchesEntity(entity, rule.trigger.filter)) {
					return false;
				}
				return this.countMatchingEntitiesExcluding(rule.trigger.filter, null, entity) == 0;
			}
			return false;
		});
	}

	public void onChestOpened(@Nullable String rarity) {
		this.dispatchRules(rule -> {
			if (!"on_chest_opened".equals(rule.trigger.type)) {
				return false;
			}
			return rule.trigger.rarity == null || rule.trigger.rarity.equalsIgnoreCase(rarity);
		});
	}

	public void onItemConsumed(@NotNull Item item) {
		Identifier itemId = Registries.ITEM.getId(item);
		this.dispatchRules(rule -> "on_item_consumed".equals(rule.trigger.type)
				&& (rule.trigger.item == null || matchesId(itemId, rule.trigger.item)));
	}

	@FunctionalInterface
	private interface TriggerMatcher {
		boolean matches(AdventureLogicDefinition.Rule rule);
	}

	private void dispatchRules(TriggerMatcher matcher) {
		if (this.definition == null || this.definition.rules == null) {
			return;
		}
		for (AdventureLogicDefinition.Rule rule : this.definition.rules) {
			if (rule == null || rule.trigger == null || rule.trigger.type == null) {
				continue;
			}
			if (rule.once && rule.id != null && this.firedOnceRules.contains(rule.id)) {
				continue;
			}
			if (!matcher.matches(rule)) {
				continue;
			}
			if (!this.checkConditions(rule.conditions)) {
				continue;
			}
			if (rule.once && rule.id != null) {
				this.firedOnceRules.add(rule.id);
			}
			if (rule.actions != null) {
				boolean prevExecuting = this.executingActions;
				this.executingActions = true;
				try {
					for (AdventureLogicDefinition.Action action : rule.actions) {
						this.executeAction(action);
					}
				} finally {
					this.executingActions = prevExecuting;
				}
			}
		}
	}

	private boolean checkConditions(@Nullable List<AdventureLogicDefinition.Condition> conditions) {
		if (conditions == null || conditions.isEmpty()) {
			return true;
		}
		for (AdventureLogicDefinition.Condition cond : conditions) {
			if (!this.evaluateCondition(cond)) {
				return false;
			}
		}
		return true;
	}

	private boolean evaluateCondition(@Nullable AdventureLogicDefinition.Condition cond) {
		if (cond == null || cond.type == null) {
			return true;
		}
		return switch (cond.type) {
			case "flag_is" -> {
				boolean actual = this.flags.getOrDefault(cond.flag, false);
				boolean expected = cond.value != null && cond.value;
				yield actual == expected;
			}
			case "player_health_full" -> {
				boolean isFull = !this.world.getPlayers().isEmpty() && this.world.getPlayers().stream().allMatch(p -> p.getHealth() >= p.getMaxHealth());
				boolean expected = cond.value == null || cond.value;
				yield isFull == expected;
			}
			case "counter_compare" -> {
				int actual = this.counters.getOrDefault(cond.counter, 0);
				double target = cond.numValue != null ? cond.numValue : (cond.min != null ? cond.min : 0);
				yield switch (cond.op != null ? cond.op : "==") {
					case "==" -> actual == target;
					case "!=" -> actual != target;
					case "<" -> actual < target;
					case "<=" -> actual <= target;
					case ">" -> actual > target;
					case ">=" -> actual >= target;
					default -> false;
				};
			}
			case "block_is" -> {
				if (cond.pos == null || cond.block == null) {
					yield false;
				}
				BlockState state = this.world.getBlockState(this.toWorldPos(cond.pos));
				Identifier id = Registries.BLOCK.getId(state.getBlock());
				yield matchesId(id, cond.block) && (cond.properties == null || matchesProperties(state, cond.properties));
			}
			case "block_pattern_matches" -> {
				if (cond.entries == null) {
					yield true;
				}
				for (AdventureLogicDefinition.PatternEntry entry : cond.entries) {
					BlockState state = this.world.getBlockState(this.toWorldPos(entry.pos));
					Identifier id = Registries.BLOCK.getId(state.getBlock());
					if (!matchesId(id, entry.block)) {
						yield false;
					}
					if (entry.properties != null && !matchesProperties(state, entry.properties)) {
						yield false;
					}
				}
				yield true;
			}
			case "block_count_in_region" -> {
				if (cond.region == null || cond.block == null) {
					yield false;
				}
				int count = this.countBlocksInRegion(cond.region, cond.block);
				boolean minOk = cond.min == null || count >= cond.min;
				boolean maxOk = cond.max == null || count <= cond.max;
				yield minOk && maxOk;
			}
			case "entities_alive" -> {
				int count = this.countMatchingEntities(cond.filter, cond.region);
				boolean minOk = cond.min == null || count >= cond.min;
				boolean maxOk = cond.max == null || count <= cond.max;
				yield minOk && maxOk;
			}
			case "all_of" -> this.checkConditions(cond.conditions);
			case "any_of" -> {
				if (cond.conditions == null || cond.conditions.isEmpty()) {
					yield false;
				}
				for (AdventureLogicDefinition.Condition sub : cond.conditions) {
					if (this.evaluateCondition(sub)) {
						yield true;
					}
				}
				yield false;
			}
			case "not" -> !this.evaluateCondition(cond.condition);
			default -> {
				Main.LOGGER.warn("Unknown adventure condition type: {}", cond.type);
				yield false;
			}
		};
	}

	private void executeAction(@Nullable AdventureLogicDefinition.Action action) {
		if (action == null || action.type == null) {
			return;
		}
		try {
			switch (action.type) {
				case "spawn_adventure_chest" -> {
					if (action.pos == null) {
						return;
					}
					BlockPos pos = this.toWorldPos(action.pos);
					String rarity = action.rarity != null ? action.rarity.toLowerCase(Locale.ROOT) : "common";
					Identifier blockId = new Identifier("fountain", "adventure_chest_" + rarity);
					Block block = Registries.BLOCK.getOrEmpty(blockId)
							.orElse(Registries.BLOCK.get(new Identifier("fountain", "adventure_chest")));
					BlockState state = block.getDefaultState();
					if (action.facing != null && state.contains(HorizontalFacingBlock.FACING)) {
						Direction dir = Direction.byName(action.facing.toLowerCase(Locale.ROOT));
						if (dir != null && dir.getAxis().isHorizontal()) {
							state = state.with(HorizontalFacingBlock.FACING, dir);
						}
					}
					this.world.setBlockState(pos, state);
				}
				case "set_block" -> {
					if (action.pos == null || action.block == null) {
						return;
					}
					BlockState state = resolveBlockState(action.block, action.properties);
					if (state != null) {
						this.world.setBlockState(this.toWorldPos(action.pos), state);
					}
				}
				case "fill" -> {
					if (action.region == null || action.block == null) {
						return;
					}
					BlockState state = resolveBlockState(action.block, action.properties);
					if (state == null) {
						return;
					}
					BlockPos min = this.toMinPos(action.region);
					BlockPos max = this.toMaxPos(action.region);
					long volume = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1);
					if (volume <= 0 || volume > 32768) {
						Main.LOGGER.warn("Ignoring adventure fill action with excessive volume {}", volume);
						return;
					}
					for (BlockPos p : BlockPos.iterate(min, max)) {
						this.world.setBlockState(p.toImmutable(), state);
					}
				}
				case "replace_blocks" -> {
					if (action.region == null || action.from == null || action.to == null) {
						return;
					}
					BlockState targetState = resolveBlockState(action.to, action.properties);
					if (targetState == null) {
						return;
					}
					BlockPos min = this.toMinPos(action.region);
					BlockPos max = this.toMaxPos(action.region);
					long volume = (long) (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1) * (max.getZ() - min.getZ() + 1);
					if (volume <= 0 || volume > 32768) {
						Main.LOGGER.warn("Ignoring adventure replace_blocks action with excessive volume {}", volume);
						return;
					}
					for (BlockPos p : BlockPos.iterate(min, max)) {
						BlockState existing = this.world.getBlockState(p);
						if (matchesId(Registries.BLOCK.getId(existing.getBlock()), action.from)) {
							this.world.setBlockState(p.toImmutable(), targetState);
						}
					}
				}
				case "spawn_mob" -> {
					if (action.entity == null || action.pos == null) {
						return;
					}
					Optional<EntityType<?>> optType = Registries.ENTITY_TYPE.getOrEmpty(new Identifier(action.entity));
					if (optType.isEmpty()) {
						Main.LOGGER.warn("Unknown entity type in adventure logic: {}", action.entity);
						return;
					}
					int count = action.count != null && action.count > 0 ? Math.min(action.count, 32) : 1;
					BlockPos pos = this.toWorldPos(action.pos);
					for (int i = 0; i < count; i++) {
						Entity entity = optType.get().create(this.world);
						if (entity != null) {
							entity.refreshPositionAndAngles(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0.0f, 0.0f);
							if (action.tag != null && !action.tag.isEmpty()) {
								entity.addCommandTag(action.tag);
							}
							this.world.spawnEntity(entity);
						}
					}
				}
				case "transform_entities" -> {
					if (action.region == null || action.fromEntity == null || action.toEntity == null) {
						return;
					}
					Optional<EntityType<?>> targetType = Registries.ENTITY_TYPE.getOrEmpty(new Identifier(action.toEntity));
					if (targetType.isEmpty()) {
						return;
					}
					Box box = this.toBox(action.region);
					for (Entity entity : new ArrayList<>(this.world.getOtherEntities(null, box))) {
						if (matchesId(Registries.ENTITY_TYPE.getId(entity.getType()), action.fromEntity)) {
							Entity replacement = targetType.get().create(this.world);
							if (replacement != null) {
								replacement.refreshPositionAndAngles(entity.getX(), entity.getY(), entity.getZ(), entity.getYaw(), entity.getPitch());
								this.world.spawnEntity(replacement);
								entity.discard();
							}
						}
					}
				}
				case "spawn_item" -> {
					if (action.item == null || action.pos == null) {
						return;
					}
					Optional<Item> optItem = Registries.ITEM.getOrEmpty(new Identifier(action.item));
					if (optItem.isEmpty()) {
						return;
					}
					int count = action.count != null && action.count > 0 ? action.count : 1;
					BlockPos pos = this.toWorldPos(action.pos);
					ItemEntity itemEntity = new ItemEntity(this.world, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, new ItemStack(optItem.get(), count));
					this.world.spawnEntity(itemEntity);
				}
				case "set_flag" -> {
					if (action.flag != null) {
						this.flags.put(action.flag, action.value != null && action.value);
					}
				}
				case "inc_counter" -> {
					if (action.counter != null) {
						int delta = action.delta != null ? action.delta : 1;
						this.counters.put(action.counter, this.counters.getOrDefault(action.counter, 0) + delta);
					}
				}
				case "start_timer" -> {
					if (action.timerId != null) {
						int delay = action.delayTicks != null ? action.delayTicks : 20;
						int repeat = action.repeatTicks != null ? action.repeatTicks : 0;
						this.timers.put(action.timerId, new TimerState(delay, repeat));
					}
				}
				case "cancel_timer" -> {
					if (action.timerId != null) {
						this.timers.remove(action.timerId);
					}
				}
				case "play_sound" -> {
					if (action.sound == null || action.pos == null) {
						return;
					}
					SoundEvent sound = Registries.SOUND_EVENT.getOrEmpty(new Identifier(action.sound)).orElse(null);
					if (sound != null) {
						float vol = action.volume != null ? action.volume : 1.0f;
						float pitch = action.pitch != null ? action.pitch : 1.0f;
						this.world.playSound(null, this.toWorldPos(action.pos), sound, SoundCategory.MASTER, vol, pitch);
					}
				}
				case "spawn_particle" -> {
					if (action.particle == null || action.pos == null) {
						return;
					}
					ParticleType<?> type = Registries.PARTICLE_TYPE.getOrEmpty(new Identifier(action.particle)).orElse(null);
					if (type instanceof ParticleEffect effect) {
						BlockPos pos = this.toWorldPos(action.pos);
						int count = action.count != null && action.count > 0 ? action.count : 8;
						this.world.spawnParticles(effect, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, count, 0.3, 0.3, 0.3, 0.05);
					}
				}
				case "send_banner" -> {
					if (action.message == null) {
						return;
					}
					BannerMessagePayload payload = new BannerMessagePayload(
							action.message,
							action.parameters != null ? action.parameters : Collections.emptyList(),
							Collections.emptyList(),
							action.bannerType != null ? action.bannerType : 5,
							action.bannerPriority != null ? action.bannerPriority : 1,
							action.bannerStyle != null ? action.bannerStyle : 0,
							action.durationSeconds != null ? action.durationSeconds : 3.0f);
					for (ServerPlayerEntity player : this.world.getPlayers()) {
						BannerMessagePayload.send(player, payload);
					}
				}
				case "set_mud_pig_dried" -> {
					boolean dried = action.value == null || action.value;
					List<? extends Entity> entities;
					if (action.region != null && action.region.length == 2) {
						entities = this.world.getOtherEntities(null, this.toBox(action.region));
					} else {
						List<Entity> all = new ArrayList<>();
						for (Entity e : this.world.iterateEntities()) {
							all.add(e);
						}
						entities = all;
					}
					for (Entity e : entities) {
						if (e.isAlive() && matchesId(Registries.ENTITY_TYPE.getId(e.getType()), "genoa:mud_pig")) {
							NbtCompound nbt = new NbtCompound();
							e.writeNbt(nbt);
							nbt.putBoolean("Dried", dried);
							e.readNbt(nbt);
						}
					}
				}
				case "run_command" -> {
					if (!isAllowedAdventureCommand(action.command)) {
						Main.LOGGER.warn("Ignoring disallowed 'run_command' adventure action '{}' in instance {}", action.command, this.instanceId);
						return;
					}
					ServerCommandSource source = new ServerCommandSource(
							this.world.getServer(),
							Vec3d.of(this.origin),
							Vec2f.ZERO,
							this.world,
							2,
							"AdventureRuntime",
							Text.literal("AdventureRuntime"),
							this.world.getServer(),
							null).withSilent();
					this.world.getServer().getCommandManager().executeWithPrefix(source, action.command);
				}
				default -> Main.LOGGER.warn("Unknown adventure action type: {}", action.type);
			}
		} catch (Exception e) {
			Main.LOGGER.error("Failed executing adventure action {} in instance {}", action.type, this.instanceId, e);
		}
	}

	static boolean isAllowedAdventureCommand(@Nullable String command) {
		if (command == null) {
			return false;
		}
		String trimmed = command.trim();
		if (trimmed.isEmpty() || trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0) {
			return false;
		}
		if (trimmed.startsWith("/")) {
			trimmed = trimmed.substring(1).trim();
		}
		if (trimmed.isEmpty()) {
			return false;
		}
		int spaceIndex = trimmed.indexOf(' ');
		String rootCommand = (spaceIndex >= 0 ? trimmed.substring(0, spaceIndex) : trimmed).toLowerCase(Locale.ROOT);
		return ALLOWED_COMMANDS.contains(rootCommand);
	}

	private boolean matchesBlockTarget(@Nullable int[] pos, @Nullable int[][] region, @Nullable String blockFilter, @NotNull BlockPos actualPos, @NotNull Identifier actualId) {
		if (!this.matchesPosOrRegion(pos, region, actualPos)) {
			return false;
		}
		return blockFilter == null || matchesId(actualId, blockFilter);
	}

	private boolean matchesPosOrRegion(@Nullable int[] pos, @Nullable int[][] region, @NotNull BlockPos actualPos) {
		if (pos != null && pos.length == 3) {
			return actualPos.equals(this.toWorldPos(pos));
		}
		if (region != null && region.length == 2) {
			BlockPos min = this.toMinPos(region);
			BlockPos max = this.toMaxPos(region);
			return actualPos.getX() >= min.getX() && actualPos.getX() <= max.getX()
					&& actualPos.getY() >= min.getY() && actualPos.getY() <= max.getY()
					&& actualPos.getZ() >= min.getZ() && actualPos.getZ() <= max.getZ();
		}
		return true;
	}

	private boolean matchesEntity(@NotNull Entity entity, @Nullable AdventureLogicDefinition.EntityFilter filter) {
		if (!(entity instanceof LivingEntity) || entity instanceof ServerPlayerEntity) {
			return false;
		}
		if (filter == null) {
			return true;
		}
		if (filter.hostileOnly != null && filter.hostileOnly && !(entity instanceof HostileEntity)) {
			return false;
		}
		if (filter.entityType != null && !matchesId(Registries.ENTITY_TYPE.getId(entity.getType()), filter.entityType)) {
			return false;
		}
		if (filter.tag != null && !entity.getCommandTags().contains(filter.tag)) {
			return false;
		}
		if (filter.muddy != null) {
			NbtCompound nbt = new NbtCompound();
			entity.writeNbt(nbt);
			boolean isMuddy = !nbt.getBoolean("Dried");
			if (isMuddy != filter.muddy) {
				return false;
			}
		}
		if (filter.region != null && !this.toBox(filter.region).contains(entity.getPos())) {
			return false;
		}
		return true;
	}

	private int countMatchingEntities(@Nullable AdventureLogicDefinition.EntityFilter filter, @Nullable int[][] overrideRegion) {
		return this.countMatchingEntitiesExcluding(filter, overrideRegion, null);
	}

	private int countMatchingEntitiesExcluding(@Nullable AdventureLogicDefinition.EntityFilter filter, @Nullable int[][] overrideRegion, @Nullable Entity excluded) {
		int[][] region = overrideRegion != null ? overrideRegion : (filter != null ? filter.region : null);
		List<? extends Entity> entities;
		if (region != null && region.length == 2) {
			entities = this.world.getOtherEntities(excluded, this.toBox(region));
		} else {
			entities = new ArrayList<>();
			for (Entity e : this.world.iterateEntities()) {
				if (e != excluded) {
					((List<Entity>) entities).add(e);
				}
			}
		}
		int count = 0;
		for (Entity e : entities) {
			if (e.isAlive() && this.matchesEntity(e, filter)) {
				count++;
			}
		}
		return count;
	}

	private int countBlocksInRegion(int[][] region, String blockFilter) {
		int count = 0;
		BlockPos min = this.toMinPos(region);
		BlockPos max = this.toMaxPos(region);
		for (BlockPos p : BlockPos.iterate(min, max)) {
			if (matchesId(Registries.BLOCK.getId(this.world.getBlockState(p).getBlock()), blockFilter)) {
				count++;
			}
		}
		return count;
	}

	private BlockPos toWorldPos(int[] coords) {
		return this.origin.add(coords[0], coords[1], coords[2]);
	}

	private BlockPos toMinPos(int[][] region) {
		BlockPos a = this.toWorldPos(region[0]);
		BlockPos b = this.toWorldPos(region[1]);
		return new BlockPos(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()));
	}

	private BlockPos toMaxPos(int[][] region) {
		BlockPos a = this.toWorldPos(region[0]);
		BlockPos b = this.toWorldPos(region[1]);
		return new BlockPos(Math.max(a.getX(), b.getX()), Math.max(a.getY(), b.getY()), Math.max(a.getZ(), b.getZ()));
	}

	private Box toBox(int[][] region) {
		BlockPos min = this.toMinPos(region);
		BlockPos max = this.toMaxPos(region);
		return new Box(min.getX(), min.getY(), min.getZ(), max.getX() + 1.0, max.getY() + 1.0, max.getZ() + 1.0);
	}

	private static boolean matchesId(Identifier actual, String expected) {
		return actual.equals(new Identifier(expected));
	}

	@Nullable
	private static BlockState resolveBlockState(String blockId, @Nullable Map<String, String> properties) {
		Block block = Registries.BLOCK.getOrEmpty(new Identifier(blockId)).orElse(null);
		if (block == null) {
			return null;
		}
		BlockState state = block.getDefaultState();
		if (properties != null) {
			for (Map.Entry<String, String> entry : properties.entrySet()) {
				Property<?> prop = state.getBlock().getStateManager().getProperty(entry.getKey());
				if (prop != null) {
					state = applyProperty(state, prop, entry.getValue());
				}
			}
		}
		return state;
	}

	private static <T extends Comparable<T>> BlockState applyProperty(BlockState state, Property<T> property, String value) {
		Optional<T> parsed = property.parse(value);
		return parsed.map(v -> state.with(property, v)).orElse(state);
	}

	private static boolean matchesProperties(BlockState state, Map<String, String> expected) {
		for (Map.Entry<String, String> entry : expected.entrySet()) {
			Property<?> prop = state.getBlock().getStateManager().getProperty(entry.getKey());
			if (prop == null) {
				return false;
			}
			Object actual = state.get(prop);
			if (!entry.getValue().equalsIgnoreCase(String.valueOf(actual))) {
				return false;
			}
		}
		return true;
	}
}
