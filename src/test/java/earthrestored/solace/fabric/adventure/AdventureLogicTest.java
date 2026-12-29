package earthrestored.solace.fabric.adventure;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AdventureLogicTest {

	@Test
	void parsesFullAdventureLogicDefinition() {
		String json = """
				{
				  "version": 1,
				  "origin": [1, 60, -2],
				  "chestRarity": "RARE",
				  "rules": [
				    {
				      "id": "init_pigs",
				      "once": true,
				      "trigger": { "type": "on_start" },
				      "actions": [
				        { "type": "set_flag", "flag": "started", "value": true },
				        { "type": "set_counter", "counter": "lamps", "delta": 0 },
				        { "type": "start_timer", "timerId": "wave_1", "delayTicks": 40, "repeatTicks": 0 }
				      ]
				    },
				    {
				      "id": "pigs_muddy",
				      "once": true,
				      "trigger": {
				        "type": "on_entity_in_region",
				        "region": [[3, 52, -2], [4, 54, 1]],
				        "filter": { "entityType": "genoa:mud_pig", "muddy": true }
				      },
				      "conditions": [
				        {
				          "type": "entities_alive",
				          "filter": { "entityType": "genoa:mud_pig", "muddy": true },
				          "min": 2
				        }
				      ],
				      "actions": [
				        { "type": "spawn_adventure_chest", "pos": [2, 53, -1], "rarity": "rare", "facing": "west" }
				      ]
				    }
				  ]
				}
				""";

		AdventureLogicDefinition def = AdventureLogicDefinition.parse(json);
		assertNotNull(def);
		assertEquals(1, def.version);
		assertArrayEquals(new int[] { 1, 60, -2 }, def.origin);
		assertEquals("RARE", def.chestRarity);
		assertEquals(2, def.rules.size());

		AdventureLogicDefinition.Rule rule2 = def.rules.get(1);
		assertEquals("pigs_muddy", rule2.id);
		assertTrue(rule2.once);
		assertEquals("on_entity_in_region", rule2.trigger.type);
		assertEquals(Boolean.TRUE, rule2.trigger.filter.muddy);
		assertEquals(1, rule2.conditions.size());
		assertEquals(2, rule2.conditions.get(0).min);
		assertEquals("spawn_adventure_chest", rule2.actions.get(0).type);
	}

	@Test
	void evaluatesFlagsCountersTimersAndCompositeConditions() {
		String json = """
				{
				  "version": 1,
				  "rules": [
				    {
				      "id": "inc_and_flag",
				      "once": false,
				      "trigger": { "type": "on_start" },
				      "actions": [
				        { "type": "set_flag", "flag": "door_open", "value": true },
				        { "type": "inc_counter", "counter": "kills", "delta": 3 },
				        { "type": "start_timer", "timerId": "check", "delayTicks": 20, "repeatTicks": 10 }
				      ]
				    }
				  ]
				}
				""";

		AdventureRuntime runtime = new AdventureRuntime("test-instance", null, json, null);
		assertFalse(runtime.getFlag("door_open"));
		assertEquals(0, runtime.getCounter("kills"));
		assertFalse(runtime.hasTimer("check"));

		assertTrue(runtime.forceTriggerRule("inc_and_flag", false));
		assertTrue(runtime.getFlag("door_open"));
		assertEquals(3, runtime.getCounter("kills"));
		assertTrue(runtime.hasTimer("check"));

		AdventureLogicDefinition.Condition flagTrue = new AdventureLogicDefinition.Condition();
		flagTrue.type = "flag_is";
		flagTrue.flag = "door_open";
		flagTrue.value = true;
		assertTrue(runtime.evaluateConditionForTest(flagTrue));

		AdventureLogicDefinition.Condition counterGte = new AdventureLogicDefinition.Condition();
		counterGte.type = "counter_compare";
		counterGte.counter = "kills";
		counterGte.op = ">=";
		counterGte.numValue = 3.0;
		assertTrue(runtime.evaluateConditionForTest(counterGte));

		AdventureLogicDefinition.Condition counterGt = new AdventureLogicDefinition.Condition();
		counterGt.type = "counter_compare";
		counterGt.counter = "kills";
		counterGt.op = ">";
		counterGt.numValue = 3.0;
		assertFalse(runtime.evaluateConditionForTest(counterGt));

		AdventureLogicDefinition.Condition allOf = new AdventureLogicDefinition.Condition();
		allOf.type = "all_of";
		allOf.conditions = List.of(flagTrue, counterGte);
		assertTrue(runtime.evaluateConditionForTest(allOf));

		AdventureLogicDefinition.Condition anyOf = new AdventureLogicDefinition.Condition();
		anyOf.type = "any_of";
		anyOf.conditions = List.of(counterGt, flagTrue);
		assertTrue(runtime.evaluateConditionForTest(anyOf));

		AdventureLogicDefinition.Condition notCond = new AdventureLogicDefinition.Condition();
		notCond.type = "not";
		notCond.condition = counterGt;
		assertTrue(runtime.evaluateConditionForTest(notCond));

		assertTrue(runtime.getDebugSummary().contains("Instance=test-instance"));
		assertTrue(runtime.getDebugSummary().contains("rules=1"));
	}

	@Test
	void forceTriggerRuleRespectsCheckConditionsAndUnknownRule() {
		String json = """
				{
				  "version": 1,
				  "rules": [
				    {
				      "id": "gated_rule",
				      "once": true,
				      "trigger": { "type": "on_start" },
				      "conditions": [
				        { "type": "flag_is", "flag": "ready", "value": true }
				      ],
				      "actions": [
				        { "type": "set_flag", "flag": "done", "value": true }
				      ]
				    }
				  ]
				}
				""";

		AdventureRuntime runtime = new AdventureRuntime("test-gated", null, json, null);
		assertFalse(runtime.forceTriggerRule("missing_rule", false));
		assertFalse(runtime.forceTriggerRule("gated_rule", true));
		assertFalse(runtime.getFlag("done"));

		runtime.setFlag("ready", true);
		assertTrue(runtime.forceTriggerRule("gated_rule", true));
		assertTrue(runtime.getFlag("done"));
	}

	@Test
	void runCommandAllowlistPermitsSafeWorldCommandsOnly() {
		assertTrue(AdventureRuntime.isAllowedAdventureCommand("summon minecraft:skeleton 0.5 35 5.5 {Health:10f}"));
		assertTrue(AdventureRuntime.isAllowedAdventureCommand("/summon minecraft:zombie 0 35 5"));
		assertTrue(AdventureRuntime.isAllowedAdventureCommand("setblock 0 35 0 minecraft:air"));
		assertTrue(AdventureRuntime.isAllowedAdventureCommand("fill 0 35 0 2 35 2 minecraft:stone"));
		assertTrue(AdventureRuntime.isAllowedAdventureCommand("particle minecraft:poof 0 35 5"));
		assertTrue(AdventureRuntime.isAllowedAdventureCommand("playsound minecraft:entity.zombie.ambient master @a"));

		assertFalse(AdventureRuntime.isAllowedAdventureCommand(null));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand(""));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("/"));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("/stop"));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("op player"));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("execute in minecraft:overworld run summon minecraft:zombie"));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("gamemode creative @a"));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("give @a minecraft:diamond 64"));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("kill @a"));
		assertFalse(AdventureRuntime.isAllowedAdventureCommand("summon minecraft:zombie 0 35 0\nstop"));

		String json = """
				{
				  "version": 1,
				  "rules": [
				    {
				      "id": "cmd_rule",
				      "once": true,
				      "trigger": { "type": "on_start" },
				      "actions": [
				        { "type": "run_command", "command": "/stop" },
				        { "type": "set_flag", "flag": "after_cmd", "value": true }
				      ]
				    }
				  ]
				}
				""";

		AdventureRuntime runtime = new AdventureRuntime("test-cmd", null, json, null);
		assertDoesNotThrow(() -> runtime.forceTriggerRule("cmd_rule", false));
		assertTrue(runtime.getFlag("after_cmd"));
	}
}
