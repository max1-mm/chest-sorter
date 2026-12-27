package dev.max1mm.chestsorter;

import java.util.Set;

/** Item groups, in the order they are laid out. Edit classify() to change what goes where. */
public enum Category {
	SHULKERS("Shulker boxes"), VALUABLES("Valuables and ores"), MUSIC("Music discs"), GEAR("Tools and armour"),
	NETHER_END("Nether and End"), WOOD("Wood"), STONE("Stone"), NATURE("Dirt and plants"),
	COLOURED("Wool, glass, concrete"), REDSTONE("Redstone"), FOOD("Food"), MOB("Mob drops"), MISC("Other");

	public final String label;

	Category(String label) {
		this.label = label;
	}

	private static final Set<String> VALUABLE = Set.of(
			"diamond", "diamond_block", "emerald", "emerald_block", "gold_ingot", "gold_nugget", "gold_block",
			"raw_gold", "raw_gold_block", "iron_ingot", "iron_nugget", "iron_block", "raw_iron", "raw_iron_block",
			"copper_ingot", "copper_nugget", "copper_block", "raw_copper", "raw_copper_block",
			"netherite_ingot", "netherite_scrap", "netherite_block", "ancient_debris",
			"netherite_upgrade_smithing_template", "lapis_lazuli", "lapis_block", "amethyst_shard", "coal",
			"coal_block", "nether_star", "beacon", "conduit", "totem_of_undying", "enchanted_golden_apple",
			"enchanted_book", "experience_bottle", "echo_shard", "heart_of_the_sea", "heavy_core",
			"trial_key", "ominous_trial_key", "dragon_egg");

	private static final Set<String> GEAR_IDS = Set.of(
			"bow", "crossbow", "arrow", "spectral_arrow", "tipped_arrow", "trident", "mace", "shield", "elytra",
			"shears", "fishing_rod", "flint_and_steel", "brush", "spyglass", "compass", "recovery_compass",
			"clock", "wolf_armor", "saddle");

	private static boolean has(String id, String... words) {
		String padded = "_" + id + "_";
		for (String w : words) {
			if (padded.contains("_" + w + "_")) return true;
		}
		return false;
	}

	private static boolean ends(String id, String... suffixes) {
		for (String s : suffixes) {
			if (id.endsWith(s)) return true;
		}
		return false;
	}

	/** id is the item's path, e.g. "oak_log". */
	public static Category classify(String id, boolean food, boolean damageable, boolean woodTag) {
		if (ends(id, "shulker_box")) return SHULKERS;
		if (id.startsWith("music_disc") || id.startsWith("disc_fragment")) return MUSIC;
		if (VALUABLE.contains(id) || ends(id, "_ore")) return VALUABLES;
		if (damageable || GEAR_IDS.contains(id) || ends(id, "_sword", "_pickaxe", "_axe", "_shovel", "_hoe",
				"_spear", "_helmet", "_chestplate", "_leggings", "_boots", "_horse_armor")) return GEAR;
		if (has(id, "nether", "netherrack", "crimson", "warped", "soul", "blackstone", "basalt", "glowstone",
				"quartz", "magma", "blaze", "ghast", "shroomlight", "weeping", "twisting", "end", "ender",
				"purpur", "chorus", "shulker", "wither", "dragon")) return NETHER_END;
		if (food || Set.of("wheat", "sugar", "egg", "cake", "milk_bucket").contains(id)) return FOOD;
		if (has(id, "redstone", "repeater", "comparator", "piston", "observer", "hopper", "dispenser",
				"dropper", "lever", "rail", "minecart", "tnt", "crafter", "target", "tripwire", "daylight")
				|| ends(id, "weighted_pressure_plate")) return REDSTONE;
		if (has(id, "sapling", "leaves", "propagule", "mushroom", "moss")) return NATURE;
		if (woodTag || has(id, "oak", "spruce", "birch", "jungle", "acacia", "mangrove", "cherry", "bamboo",
				"poplar", "wooden", "log", "wood", "planks", "stick", "chest", "barrel", "ladder", "bowl",
				"charcoal", "crafting")) return WOOD;
		if (!id.equals("glass_bottle") && has(id, "wool", "carpet", "concrete", "terracotta", "glass", "dye",
				"bed", "banner", "candle")) return COLOURED;
		for (String token : id.split("_")) {
			if (token.endsWith("stone")) return STONE;
		}
		if (has(id, "deepslate", "granite", "diorite", "andesite", "tuff", "calcite", "brick", "bricks",
				"prismarine", "obsidian", "furnace", "sulfur", "cinnabar")) return STONE;
		if (has(id, "dirt", "grass", "sand", "gravel", "clay", "mud", "podzol", "mycelium", "snow", "snowball",
				"ice", "seeds", "kelp", "cactus", "cane", "vine", "vines", "lily", "fern", "bush", "azalea",
				"dandelion", "poppy", "tulip", "orchid", "allium", "bluet", "daisy", "cornflower", "lilac",
				"peony", "rose", "sunflower", "roots", "coral", "flower", "petals")) return NATURE;
		if (has(id, "bone", "string", "gunpowder", "slime", "leather", "feather", "ink", "membrane", "hide",
				"foot", "honeycomb", "scute", "breeze", "nautilus")) return MOB;
		return MISC;
	}
}
