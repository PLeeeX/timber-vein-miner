package com.timbervein.config;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * JSON-serializable configuration for Timber & Vein Miner.
 * All fields are validated and clamped to safe server bounds on load/reload.
 */
public final class TimberVeinConfig {
	public static final int CURRENT_CONFIG_VERSION = 1;
	public static final int DEFAULT_TIMBER_MAX_LOGS = 256;
	public static final int DEFAULT_TIMBER_MAX_HORIZONTAL_RADIUS = 12;
	public static final int DEFAULT_LEAF_DECAY_TARGET_TICKS = 60; // 3.0 seconds
	public static final int DEFAULT_LEAF_DECAY_MAX_PER_TICK = 64;
	public static final int DEFAULT_LEAF_DECAY_GLOBAL_BUDGET = 128;
	public static final int DEFAULT_VEIN_MAX_ORES = 64;
	public static final int DEFAULT_MAX_BREAK_PARTICLES_PER_CHAIN = 32;

	public int configVersion = CURRENT_CONFIG_VERSION;

	// Timber (Tree Felling)
	public boolean timberEnabled = true;
	public int timberMaxLogs = DEFAULT_TIMBER_MAX_LOGS;
	public int timberMaxHorizontalRadius = DEFAULT_TIMBER_MAX_HORIZONTAL_RADIUS;
	public boolean timberRequireAxe = true;
	public boolean timberRequireLeaves = true;
	public boolean timberLockDropsXZ = true;

	// Leaf Decay (<= 3s TPS-safe target)
	public boolean leafDecayEnabled = true;
	public int leafDecayTargetTicks = DEFAULT_LEAF_DECAY_TARGET_TICKS;
	public int leafDecayMaxPerTick = DEFAULT_LEAF_DECAY_MAX_PER_TICK;
	public int leafDecayGlobalTickBudget = DEFAULT_LEAF_DECAY_GLOBAL_BUDGET;

	// Vein Miner (Ores)
	public boolean veinMinerEnabled = true;
	public int veinMaxOres = DEFAULT_VEIN_MAX_ORES;
	public boolean veinRequireCorrectTool = true;
	public boolean excludeRawOreBlocks = true;

	// Activation & Tool Durability
	public boolean invertSneak = false;
	public boolean damageToolPerBlock = true;
	public boolean preventToolBreak = false;
	public int maxBreakParticlesPerChain = DEFAULT_MAX_BREAK_PARTICLES_PER_CHAIN;

	// Configurable Ore Targets & Exclusions
	public List<String> oreTags = new ArrayList<>(defaultOreTags());
	public List<String> oreBlocks = new ArrayList<>(defaultOreBlocks());
	public List<String> excludedOreBlocks = new ArrayList<>(defaultExcludedOreBlocks());

	// Runtime compiled lookups (excluded from JSON via transient)
	private transient List<TagKey<Block>> compiledOreTags = Collections.emptyList();
	private transient Set<Identifier> compiledOreBlocks = Collections.emptySet();
	private transient Set<Identifier> compiledExcludedOreBlocks = Collections.emptySet();
	private transient Map<Block, Boolean> targetOreCache = new ConcurrentHashMap<>();

	public static TimberVeinConfig createDefault() {
		TimberVeinConfig config = new TimberVeinConfig();
		config.validateAndSanitize();
		return config;
	}

	public static List<String> defaultOreTags() {
		return List.of(
			"minecraft:ores",
			"minecraft:coal_ores",
			"minecraft:iron_ores",
			"minecraft:copper_ores",
			"minecraft:gold_ores",
			"minecraft:redstone_ores",
			"minecraft:lapis_ores",
			"minecraft:diamond_ores",
			"minecraft:emerald_ores",
			"c:ores"
		);
	}

	public static List<String> defaultOreBlocks() {
		return List.of(
			"minecraft:coal_ore",
			"minecraft:deepslate_coal_ore",
			"minecraft:iron_ore",
			"minecraft:deepslate_iron_ore",
			"minecraft:copper_ore",
			"minecraft:deepslate_copper_ore",
			"minecraft:gold_ore",
			"minecraft:deepslate_gold_ore",
			"minecraft:nether_gold_ore",
			"minecraft:redstone_ore",
			"minecraft:deepslate_redstone_ore",
			"minecraft:lapis_ore",
			"minecraft:deepslate_lapis_ore",
			"minecraft:emerald_ore",
			"minecraft:deepslate_emerald_ore",
			"minecraft:diamond_ore",
			"minecraft:deepslate_diamond_ore",
			"minecraft:nether_quartz_ore",
			"minecraft:ancient_debris"
		);
	}

	public static List<String> defaultExcludedOreBlocks() {
		return List.of(
			"minecraft:raw_iron_block",
			"minecraft:raw_copper_block",
			"minecraft:raw_gold_block"
		);
	}

	public void validateAndSanitize() {
		this.timberMaxLogs = clamp(this.timberMaxLogs, 1, 2048);
		this.timberMaxHorizontalRadius = clamp(this.timberMaxHorizontalRadius, 2, 32);
		this.leafDecayTargetTicks = clamp(this.leafDecayTargetTicks, 10, 200);
		this.leafDecayMaxPerTick = clamp(this.leafDecayMaxPerTick, 4, 512);
		this.leafDecayGlobalTickBudget = clamp(this.leafDecayGlobalTickBudget, 8, 1024);
		if (this.leafDecayGlobalTickBudget < this.leafDecayMaxPerTick) {
			this.leafDecayGlobalTickBudget = this.leafDecayMaxPerTick;
		}
		this.veinMaxOres = clamp(this.veinMaxOres, 1, 512);
		this.maxBreakParticlesPerChain = clamp(this.maxBreakParticlesPerChain, 0, 512);

		this.oreTags = sanitizeIdentifierList(this.oreTags, defaultOreTags());
		this.oreBlocks = sanitizeIdentifierList(this.oreBlocks, defaultOreBlocks());
		this.excludedOreBlocks = sanitizeIdentifierList(this.excludedOreBlocks, defaultExcludedOreBlocks());

		// Ensure vanilla raw ore blocks are always present in exclusions when raw block exclusion is active
		if (this.excludeRawOreBlocks) {
			LinkedHashSet<String> merged = new LinkedHashSet<>(this.excludedOreBlocks);
			merged.addAll(defaultExcludedOreBlocks());
			this.excludedOreBlocks = new ArrayList<>(merged);
		}

		rebuildLookups();
	}

	private void rebuildLookups() {
		List<TagKey<Block>> tags = new ArrayList<>();
		for (String raw : this.oreTags) {
			Identifier id = Identifier.tryParse(stripHashPrefix(raw));
			if (id != null) {
				tags.add(TagKey.create(Registries.BLOCK, id));
			}
		}
		this.compiledOreTags = Collections.unmodifiableList(tags);

		Set<Identifier> blocks = new HashSet<>();
		for (String raw : this.oreBlocks) {
			Identifier id = Identifier.tryParse(raw);
			if (id != null) {
				blocks.add(id);
			}
		}
		this.compiledOreBlocks = Collections.unmodifiableSet(blocks);

		Set<Identifier> excluded = new HashSet<>();
		for (String raw : this.excludedOreBlocks) {
			Identifier id = Identifier.tryParse(raw);
			if (id != null) {
				excluded.add(id);
			}
		}
		this.compiledExcludedOreBlocks = Collections.unmodifiableSet(excluded);
		if (this.targetOreCache == null) {
			this.targetOreCache = new ConcurrentHashMap<>();
		} else {
			this.targetOreCache.clear();
		}
	}

	/**
	 * Clears per-block runtime evaluation caches (e.g. after datapack tag reload).
	 */
	public void clearRuntimeCaches() {
		if (this.targetOreCache != null) {
			this.targetOreCache.clear();
		}
	}

	public boolean isSneakConditionMet(ServerPlayer player) {
		if (player == null) {
			return false;
		}
		boolean sneaking = player.isShiftKeyDown();
		return this.invertSneak ? !sneaking : sneaking;
	}

	/**
	 * Determines whether the given block state is an eligible natural ore block for Vein Miner.
	 * Raw ore storage blocks (raw_*_block, etc.) and explicitly excluded blocks are always rejected.
	 * Results are cached per Block instance and invalidated on config/datapack reload.
	 */
	public boolean isTargetOre(BlockState state) {
		if (state == null || state.isAir()) {
			return false;
		}
		Block block = state.getBlock();
		Map<Block, Boolean> cache = this.targetOreCache;
		if (cache != null) {
			Boolean cached = cache.get(block);
			if (cached != null) {
				return cached;
			}
		}

		boolean result = evaluateTargetOre(block, state);
		if (cache != null) {
			cache.put(block, result);
		}
		return result;
	}

	private boolean evaluateTargetOre(Block block, BlockState state) {
		Identifier id = BuiltInRegistries.BLOCK.getKey(block);
		if (id == null) {
			return false;
		}

		if (this.compiledExcludedOreBlocks.contains(id)) {
			return false;
		}
		if (this.excludeRawOreBlocks && isRawOreStorageBlockId(id)) {
			return false;
		}

		if (this.compiledOreBlocks.contains(id)) {
			return true;
		}
		for (TagKey<Block> tag : this.compiledOreTags) {
			if (state.is(tag)) {
				return true;
			}
		}
		return false;
	}

	public static boolean isRawOreStorageBlockId(Identifier id) {
		if (id == null) {
			return false;
		}
		String path = id.getPath().toLowerCase(Locale.ROOT);
		return (path.startsWith("raw_") && path.endsWith("_block"))
			|| path.startsWith("block_of_raw_")
			|| path.contains("raw_ore_block");
	}

	public List<TagKey<Block>> getCompiledOreTags() {
		return this.compiledOreTags;
	}

	public Set<Identifier> getCompiledOreBlocks() {
		return this.compiledOreBlocks;
	}

	public Set<Identifier> getCompiledExcludedOreBlocks() {
		return this.compiledExcludedOreBlocks;
	}

	private static int clamp(int value, int min, int max) {
		return Math.max(min, Math.min(max, value));
	}

	private static List<String> sanitizeIdentifierList(List<String> input, List<String> fallback) {
		if (input == null) {
			return new ArrayList<>(fallback);
		}
		LinkedHashSet<String> cleaned = new LinkedHashSet<>();
		for (String entry : input) {
			if (entry == null) {
				continue;
			}
			String trimmed = stripHashPrefix(entry.trim());
			if (trimmed.isEmpty()) {
				continue;
			}
			Identifier parsed = Identifier.tryParse(trimmed);
			if (parsed != null) {
				cleaned.add(parsed.toString());
			}
		}
		return new ArrayList<>(cleaned);
	}

	private static String stripHashPrefix(String value) {
		return value.startsWith("#") ? value.substring(1) : value;
	}
}
