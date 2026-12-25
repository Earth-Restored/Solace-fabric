package earthrestored.solace.fabric.adventure;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.block.BlockState;
import net.minecraft.command.argument.BlockPosArgumentType;
import net.minecraft.registry.Registries;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import earthrestored.solace.fabric.Main;
import earthrestored.solace.fabric.dimension.BuildplateDimensionManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class AdventureCommands {
	private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().create();

	private AdventureCommands() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
				CommandManager.literal("adventure")
						.requires(source -> source.hasPermissionLevel(2))
						.then(CommandManager.literal("dump_pattern")
								.then(CommandManager.argument("from", BlockPosArgumentType.blockPos())
										.then(CommandManager.argument("to", BlockPosArgumentType.blockPos())
												.executes(ctx -> executeDumpPattern(
														ctx.getSource(),
														BlockPosArgumentType.getBlockPos(ctx, "from"),
														BlockPosArgumentType.getBlockPos(ctx, "to"))))))
						.then(CommandManager.literal("test_logic")
								.executes(ctx -> executeStatus(ctx.getSource()))
								.then(CommandManager.literal("status")
										.executes(ctx -> executeStatus(ctx.getSource())))
								.then(CommandManager.literal("trigger")
										.then(CommandManager.argument("ruleId", StringArgumentType.word())
												.executes(ctx -> executeTrigger(
														ctx.getSource(),
														StringArgumentType.getString(ctx, "ruleId"),
														false))
												.then(CommandManager.argument("checkConditions", BoolArgumentType.bool())
														.executes(ctx -> executeTrigger(
																ctx.getSource(),
																StringArgumentType.getString(ctx, "ruleId"),
																BoolArgumentType.getBool(ctx, "checkConditions"))))))
								.then(CommandManager.literal("set_flag")
										.then(CommandManager.argument("name", StringArgumentType.word())
												.then(CommandManager.argument("value", BoolArgumentType.bool())
														.executes(ctx -> executeSetFlag(
																ctx.getSource(),
																StringArgumentType.getString(ctx, "name"),
																BoolArgumentType.getBool(ctx, "value"))))))
								.then(CommandManager.literal("set_counter")
										.then(CommandManager.argument("name", StringArgumentType.word())
												.then(CommandManager.argument("value", IntegerArgumentType.integer())
														.executes(ctx -> executeSetCounter(
																ctx.getSource(),
																StringArgumentType.getString(ctx, "name"),
																IntegerArgumentType.getInteger(ctx, "value")))))))));
	}

	private static int executeDumpPattern(ServerCommandSource source, BlockPos from, BlockPos to) {
		ServerWorld world = source.getWorld();
		BlockPos min = new BlockPos(
				Math.min(from.getX(), to.getX()),
				Math.min(from.getY(), to.getY()),
				Math.min(from.getZ(), to.getZ()));
		BlockPos max = new BlockPos(
				Math.max(from.getX(), to.getX()),
				Math.max(from.getY(), to.getY()),
				Math.max(from.getZ(), to.getZ()));

		List<Map<String, Object>> entries = new ArrayList<>();
		for (BlockPos pos : BlockPos.iterate(min, max)) {
			BlockState state = world.getBlockState(pos);
			Identifier id = Registries.BLOCK.getId(state.getBlock());
			if (state.isAir() || "fountain:solid_air".equals(id.toString())) {
				continue;
			}
			Map<String, Object> entry = new LinkedHashMap<>();
			entry.put("pos", new int[] { pos.getX(), pos.getY(), pos.getZ() });
			entry.put("block", id.toString());
			if (!state.getProperties().isEmpty()) {
				Map<String, String> props = new LinkedHashMap<>();
				for (Property<?> prop : state.getProperties()) {
					props.put(prop.getName(), getPropertyValueString(state, prop));
				}
				entry.put("properties", props);
			}
			entries.add(entry);
		}

		String json = PRETTY_GSON.toJson(entries);
		Main.LOGGER.info("Adventure dump_pattern ({} blocks):\n{}", entries.size(), json);
		source.sendFeedback(() -> Text.literal("Dumped " + entries.size() + " blocks to server log."), false);
		return entries.size();
	}

	@SuppressWarnings("unchecked")
	private static <T extends Comparable<T>> String getPropertyValueString(BlockState state, Property<T> prop) {
		return prop.name(state.get(prop));
	}

	private static AdventureRuntime getRuntime(ServerCommandSource source) {
		BuildplateDimensionManager manager = BuildplateDimensionManager.getActiveInstance();
		return manager != null ? manager.getAdventureRuntime(source.getWorld()) : null;
	}

	private static int executeStatus(ServerCommandSource source) {
		AdventureRuntime runtime = getRuntime(source);
		if (runtime == null) {
			source.sendError(Text.literal("No active AdventureRuntime in this dimension."));
			return 0;
		}
		source.sendFeedback(() -> Text.literal(runtime.getDebugSummary()), false);
		return 1;
	}

	private static int executeTrigger(ServerCommandSource source, String ruleId, boolean checkConditions) {
		AdventureRuntime runtime = getRuntime(source);
		if (runtime == null) {
			source.sendError(Text.literal("No active AdventureRuntime in this dimension."));
			return 0;
		}
		boolean fired = runtime.forceTriggerRule(ruleId, checkConditions);
		if (fired) {
			source.sendFeedback(() -> Text.literal("Triggered adventure rule: " + ruleId), false);
			return 1;
		} else {
			source.sendError(Text.literal("Rule '" + ruleId + "' not found or conditions not met."));
			return 0;
		}
	}

	private static int executeSetFlag(ServerCommandSource source, String name, boolean value) {
		AdventureRuntime runtime = getRuntime(source);
		if (runtime == null) {
			source.sendError(Text.literal("No active AdventureRuntime in this dimension."));
			return 0;
		}
		runtime.setFlag(name, value);
		source.sendFeedback(() -> Text.literal("Set flag '" + name + "' = " + value), false);
		return 1;
	}

	private static int executeSetCounter(ServerCommandSource source, String name, int value) {
		AdventureRuntime runtime = getRuntime(source);
		if (runtime == null) {
			source.sendError(Text.literal("No active AdventureRuntime in this dimension."));
			return 0;
		}
		runtime.setCounter(name, value);
		source.sendFeedback(() -> Text.literal("Set counter '" + name + "' = " + value), false);
		return 1;
	}
}
