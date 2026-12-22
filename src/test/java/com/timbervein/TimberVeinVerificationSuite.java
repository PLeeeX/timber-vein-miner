package com.timbervein;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.CommandNode;
import com.timbervein.command.TimberVeinCommand;
import com.timbervein.config.TimberVeinConfig;
import com.timbervein.config.TimberVeinConfigManager;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.PermissionSet;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Automated verification suite executed during Gradle `check` / `build`.
 */
public final class TimberVeinVerificationSuite {
	private static int passed = 0;

	public static void main(String[] args) throws Exception {
		testDefaultConfigAndSanitization();
		testRawOreStorageBlockClassification();
		testConfigManagerFileLifecycle();
		testCommandRegistrationAndPermissions();
		testLanguageKeyParity();
		testMinecraftVersionRangePredicate();
		System.out.println("[TimberVeinVerificationSuite] ALL " + passed + " ASSERTIONS PASSED.");
	}

	private static void testDefaultConfigAndSanitization() {
		TimberVeinConfig defaults = TimberVeinConfig.createDefault();
		assertTrue(defaults.timberEnabled, "timberEnabled default true");
		assertEquals(TimberVeinConfig.DEFAULT_TIMBER_MAX_LOGS, defaults.timberMaxLogs, "timberMaxLogs default 256");
		assertEquals(TimberVeinConfig.DEFAULT_LEAF_DECAY_TARGET_TICKS, defaults.leafDecayTargetTicks, "leafDecayTargetTicks default 60");
		assertEquals(TimberVeinConfig.DEFAULT_VEIN_MAX_ORES, defaults.veinMaxOres, "veinMaxOres default 64");
		assertTrue(defaults.excludeRawOreBlocks, "excludeRawOreBlocks default true");
		assertFalse(defaults.invertSneak, "invertSneak default false");
		assertTrue(defaults.getCompiledOreTags().size() >= 10, "Compiled ore tags populated");
		assertTrue(defaults.getCompiledOreBlocks().size() >= 19, "Compiled ore blocks populated");
		assertTrue(defaults.getCompiledExcludedOreBlocks().size() >= 3, "Compiled excluded raw ore blocks populated");

		TimberVeinConfig extreme = new TimberVeinConfig();
		extreme.timberMaxLogs = 99999;
		extreme.timberMaxHorizontalRadius = 0;
		extreme.leafDecayTargetTicks = 1;
		extreme.leafDecayMaxPerTick = 300;
		extreme.leafDecayGlobalTickBudget = 16; // must be raised to >= leafDecayMaxPerTick
		extreme.veinMaxOres = -5;
		extreme.maxBreakParticlesPerChain = 10000;
		extreme.oreTags = new ArrayList<>(List.of("#minecraft:ores", "INVALID TAG", "", "c:ores"));
		extreme.excludedOreBlocks = new ArrayList<>(); // empty, but excludeRawOreBlocks=true must restore vanilla raw blocks
		extreme.validateAndSanitize();

		assertEquals(2048, extreme.timberMaxLogs, "timberMaxLogs clamped to 2048");
		assertEquals(2, extreme.timberMaxHorizontalRadius, "timberMaxHorizontalRadius clamped to 2");
		assertEquals(10, extreme.leafDecayTargetTicks, "leafDecayTargetTicks clamped to 10");
		assertEquals(300, extreme.leafDecayMaxPerTick, "leafDecayMaxPerTick kept at 300");
		assertEquals(300, extreme.leafDecayGlobalTickBudget, "leafDecayGlobalTickBudget raised to leafDecayMaxPerTick");
		assertEquals(1, extreme.veinMaxOres, "veinMaxOres clamped to 1");
		assertEquals(512, extreme.maxBreakParticlesPerChain, "maxBreakParticlesPerChain clamped to 512");
		assertEquals(2, extreme.getCompiledOreTags().size(), "Invalid ore tags filtered and '#' prefix normalized");
		assertTrue(extreme.getCompiledExcludedOreBlocks().contains(Identifier.parse("minecraft:raw_iron_block")), "Vanilla raw_iron_block restored in exclusions");
		assertTrue(extreme.getCompiledExcludedOreBlocks().contains(Identifier.parse("minecraft:raw_copper_block")), "Vanilla raw_copper_block restored in exclusions");
		assertTrue(extreme.getCompiledExcludedOreBlocks().contains(Identifier.parse("minecraft:raw_gold_block")), "Vanilla raw_gold_block restored in exclusions");
	}

	private static void testRawOreStorageBlockClassification() {
		assertTrue(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("minecraft:raw_iron_block")), "raw_iron_block excluded");
		assertTrue(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("minecraft:raw_copper_block")), "raw_copper_block excluded");
		assertTrue(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("minecraft:raw_gold_block")), "raw_gold_block excluded");
		assertTrue(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("examplemod:block_of_raw_tin")), "block_of_raw_tin excluded");
		assertTrue(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("examplemod:custom_raw_ore_block")), "custom_raw_ore_block excluded");
		assertFalse(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("minecraft:iron_ore")), "iron_ore allowed");
		assertFalse(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("minecraft:deepslate_diamond_ore")), "deepslate_diamond_ore allowed");
		assertFalse(TimberVeinConfig.isRawOreStorageBlockId(Identifier.parse("minecraft:ancient_debris")), "ancient_debris allowed");
		assertFalse(TimberVeinConfig.isRawOreStorageBlockId(null), "null identifier returns false");
	}

	private static void testConfigManagerFileLifecycle() throws Exception {
		Path tempDir = Files.createTempDirectory("timbervein-verify-");
		Path cfgPath = tempDir.resolve("timbervein.json");
		Path bakPath = TimberVeinConfigManager.getBackupPath(cfgPath);

		try {
			// 1. Initial creation writes configVersion=1 and validated .bak backup
			assertTrue(TimberVeinConfigManager.loadOrCreate(cfgPath), "Initial default config creation succeeds");
			assertTrue(Files.exists(cfgPath), "timbervein.json created on disk");
			assertTrue(Files.exists(bakPath), "timbervein.json.bak created on disk");
			assertEquals(TimberVeinConfig.CURRENT_CONFIG_VERSION, TimberVeinConfigManager.get().configVersion, "Default configVersion == 1");
			assertEquals(256, TimberVeinConfigManager.get().timberMaxLogs, "Initial active timberMaxLogs == 256");

			// 2. Legacy config without configVersion migrates cleanly and updates both .json and .bak
			String legacyJson = """
				{
				  "timberEnabled": true,
				  "timberMaxLogs": 128,
				  "veinMaxOres": 48,
				  "invertSneak": true,
				  "preventToolBreak": true
				}
				""";
			Files.writeString(cfgPath, legacyJson, StandardCharsets.UTF_8);
			assertTrue(TimberVeinConfigManager.reload(cfgPath), "Reloading legacy config succeeds and migrates");
			assertEquals(TimberVeinConfig.CURRENT_CONFIG_VERSION, TimberVeinConfigManager.get().configVersion, "Migrated configVersion == 1");
			assertEquals(128, TimberVeinConfigManager.get().timberMaxLogs, "Reloaded timberMaxLogs == 128");
			assertEquals(48, TimberVeinConfigManager.get().veinMaxOres, "Reloaded veinMaxOres == 48");
			assertTrue(TimberVeinConfigManager.get().invertSneak, "Reloaded invertSneak == true");
			assertTrue(TimberVeinConfigManager.get().preventToolBreak, "Reloaded preventToolBreak == true");
			JsonObject persistedMain = JsonParser.parseString(Files.readString(cfgPath, StandardCharsets.UTF_8)).getAsJsonObject();
			JsonObject persistedBak = JsonParser.parseString(Files.readString(bakPath, StandardCharsets.UTF_8)).getAsJsonObject();
			assertEquals(1, persistedMain.get("configVersion").getAsInt(), "Persisted main config has configVersion=1");
			assertEquals(1, persistedBak.get("configVersion").getAsInt(), "Persisted backup config has configVersion=1");
			assertEquals(128, persistedBak.get("timberMaxLogs").getAsInt(), "Backup updated with migrated valid timberMaxLogs=128");

			// 3. Corrupt JSON during live reload returns false and preserves both active config and valid .bak
			Files.writeString(cfgPath, "{ broken json", StandardCharsets.UTF_8);
			assertFalse(TimberVeinConfigManager.reload(cfgPath), "Corrupt JSON live reload returns false");
			assertEquals(128, TimberVeinConfigManager.get().timberMaxLogs, "Previous valid timberMaxLogs retained after corrupt reload");
			assertTrue(TimberVeinConfigManager.get().invertSneak, "Previous valid invertSneak retained after corrupt reload");
			assertTrue(Files.exists(bakPath), "Validated .bak remains intact after corrupt reload");

			// 4. Corrupt JSON on startup recovers from validated .bak
			assertTrue(TimberVeinConfigManager.loadOrCreate(cfgPath), "Boot load recovers from validated .bak");
			assertEquals(128, TimberVeinConfigManager.get().timberMaxLogs, "Recovered timberMaxLogs == 128 from .bak");
			assertTrue(TimberVeinConfigManager.get().preventToolBreak, "Recovered preventToolBreak == true from .bak");
		} finally {
			Files.deleteIfExists(cfgPath);
			Files.deleteIfExists(bakPath);
			Files.deleteIfExists(tempDir.resolve("timbervein.json.tmp"));
			Files.deleteIfExists(tempDir.resolve("timbervein.json.bak.tmp"));
			Files.deleteIfExists(tempDir);
		}
	}

	private static void testCommandRegistrationAndPermissions() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
		TimberVeinCommand.registerCommands(dispatcher, null, Commands.CommandSelection.INTEGRATED);

		CommandNode<CommandSourceStack> root = dispatcher.getRoot().getChild("timbervein");
		assertTrue(root != null && root.getCommand() != null, "/timbervein executable root node registered");
		CommandNode<CommandSourceStack> statusNode = root.getChild("status");
		assertTrue(statusNode != null && statusNode.getCommand() != null, "/timbervein status executable node registered");
		CommandNode<CommandSourceStack> reloadNode = root.getChild("reload");
		assertTrue(reloadNode != null && reloadNode.getCommand() != null, "/timbervein reload executable node registered");

		assertFalse(TimberVeinCommand.hasOperatorPermission((CommandSourceStack) null), "Null source denied");
		assertFalse(TimberVeinCommand.hasOperatorPermission((PermissionSet) null), "Null permission set denied");
		assertFalse(TimberVeinCommand.hasOperatorPermission(PermissionSet.NO_PERMISSIONS), "Non-OP denied /timbervein");
		assertTrue(TimberVeinCommand.hasOperatorPermission(PermissionSet.ALL_PERMISSIONS), "OP allowed /timbervein");
		assertTrue(root.getRequirement() instanceof PermissionProviderCheck<?>, "Brigadier requirement must be vanilla PermissionProviderCheck for MC 26.4.1+ CommandBox");
		PermissionProviderCheck<?> providerCheck = (PermissionProviderCheck<?>) root.getRequirement();
		assertFalse(providerCheck.test(() -> PermissionSet.NO_PERMISSIONS), "PermissionProviderCheck must deny non-OP");
		assertTrue(providerCheck.test(() -> PermissionSet.ALL_PERMISSIONS), "PermissionProviderCheck must allow OP");
	}

	private static void testLanguageKeyParity() throws Exception {
		Path enPath = Path.of("src/main/resources/assets/timbervein/lang/en_us.json");
		Path jaPath = Path.of("src/main/resources/assets/timbervein/lang/ja_jp.json");
		assertTrue(Files.exists(enPath), "en_us.json exists");
		assertTrue(Files.exists(jaPath), "ja_jp.json exists");

		JsonObject enObj = JsonParser.parseString(Files.readString(enPath, StandardCharsets.UTF_8)).getAsJsonObject();
		JsonObject jaObj = JsonParser.parseString(Files.readString(jaPath, StandardCharsets.UTF_8)).getAsJsonObject();
		assertEquals(enObj.keySet(), jaObj.keySet(), "en_us.json and ja_jp.json keys must match exactly");
	}

	private static void testMinecraftVersionRangePredicate() throws Exception {
		VersionPredicate predicate = VersionPredicate.parse(">=26.3 <27.0");
		assertFalse(predicate.test(Version.parse("26.1")), "MC 26.1 excluded by >=26.3 <27.0");
		assertFalse(predicate.test(Version.parse("26.2")), "MC 26.2 excluded by >=26.3 <27.0");
		assertTrue(predicate.test(Version.parse("26.3")), "MC 26.3 matched by >=26.3 <27.0");
		assertTrue(predicate.test(Version.parse("26.4")), "MC 26.4 matched by >=26.3 <27.0");
		assertTrue(predicate.test(Version.parse("26.4.1")), "MC 26.4.1 matched by >=26.3 <27.0");
		assertFalse(predicate.test(Version.parse("27.0")), "MC 27.0 excluded by >=26.3 <27.0");
	}

	private static void assertTrue(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError("Assertion failed: " + message);
		}
		passed++;
	}

	private static void assertFalse(boolean condition, String message) {
		if (condition) {
			throw new AssertionError("Assertion failed (expected false): " + message);
		}
		passed++;
	}

	private static void assertEquals(Object expected, Object actual, String message) {
		if (expected == null ? actual != null : !expected.equals(actual)) {
			throw new AssertionError("Assertion failed: " + message + " (expected=" + expected + ", actual=" + actual + ")");
		}
		passed++;
	}
}
