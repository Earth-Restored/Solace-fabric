package earthrestored.solace.fabric.adventure;

import com.google.gson.Gson;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

public final class AdventureLogicDefinition {
	private static final Gson GSON = new Gson();

	public int version = 1;
	public int[] origin;
	public String chestRarity;
	public List<Rule> rules;

	@Nullable
	public static AdventureLogicDefinition parse(@Nullable String json) {
		if (json == null || json.isBlank()) {
			return null;
		}
		AdventureLogicDefinition def = GSON.fromJson(json, AdventureLogicDefinition.class);
		if (def == null || def.rules == null) {
			return null;
		}
		return def;
	}

	public static final class Rule {
		public String id;
		public boolean once = false;
		public Trigger trigger;
		public List<Condition> conditions;
		public List<Action> actions;
	}

	public static final class EntityFilter {
		public String entityType;
		public String tag;
		public Boolean hostileOnly;
		public Boolean muddy;
		public int[][] region;
	}

	public static final class Trigger {
		public String type;
		public int[] pos;
		public int[][] region;
		public String block;
		public String fromBlock;
		public String toBlock;
		public Map<String, String> properties;
		public String entityType;
		public EntityFilter filter;
		public String timerId;
		public String rarity;
		public String item;
	}

	public static final class PatternEntry {
		public int[] pos;
		public String block;
		public Map<String, String> properties;
	}

	public static final class Condition {
		public String type;
		public String flag;
		public Boolean value;
		public String counter;
		public String op;
		public Double numValue;
		public int[] pos;
		public int[][] region;
		public String block;
		public Map<String, String> properties;
		public List<PatternEntry> entries;
		public EntityFilter filter;
		public Integer min;
		public Integer max;
		public List<Condition> conditions;
		public Condition condition;
	}

	public static final class Action {
		public String type;
		public int[] pos;
		public int[][] region;
		public String block;
		public Map<String, String> properties;
		public String from;
		public String to;
		public String rarity;
		public String facing;
		public String entity;
		public String fromEntity;
		public String toEntity;
		public String item;
		public Integer count;
		public String tag;
		public String flag;
		public Boolean value;
		public String counter;
		public Integer delta;
		public String timerId;
		public Integer delayTicks;
		public Integer repeatTicks;
		public String sound;
		public Float volume;
		public Float pitch;
		public String particle;
		public String message;
		public List<String> parameters;
		public Integer bannerType;
		public Integer bannerPriority;
		public Integer bannerStyle;
		public Float durationSeconds;
		public String command;
	}
}
