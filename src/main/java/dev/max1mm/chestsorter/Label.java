package dev.max1mm.chestsorter;

import java.util.Collection;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** What a named shulker box asks for, worked out from the words in its name. */
public record Label(Set<Category> categories, Set<String> words) {
	private static final Set<String> FILLER = Set.of("and", "the", "for", "box", "boxes", "shulker", "shulkers",
			"stuff", "items", "things", "block", "blocks", "all", "only", "spare", "extra");

	private static final Map<Category, List<String>> ALIASES = Map.ofEntries(
			Map.entry(Category.VALUABLES, List.of("valuable", "valuables", "loot", "treasure", "gems", "precious", "money")),
			Map.entry(Category.MUSIC, List.of("music", "disc", "discs", "record", "records")),
			Map.entry(Category.GEAR, List.of("tool", "tools", "gear", "armor", "armour", "weapon", "weapons", "equipment", "kit")),
			Map.entry(Category.NETHER_END, List.of("nether", "end")),
			Map.entry(Category.WOOD, List.of("wood", "wooden")),
			Map.entry(Category.STONE, List.of("stone", "stones", "rocks")),
			Map.entry(Category.NATURE, List.of("dirt", "nature", "plants", "farm")),
			Map.entry(Category.COLOURED, List.of("colour", "colours", "color", "colors", "coloured", "colored", "decor", "decoration", "decorations")),
			Map.entry(Category.REDSTONE, List.of("redstone")),
			Map.entry(Category.FOOD, List.of("food", "foods", "snacks")),
			Map.entry(Category.MOB, List.of("mob", "mobs", "drops")),
			Map.entry(Category.MISC, List.of("misc", "random", "junk", "other")));

	/** Returns null if the name says nothing recognisable. allIds lists every item path in the game. */
	public static Label parse(String name, Collection<String> allIds) {
		Set<Category> categories = EnumSet.noneOf(Category.class);
		Set<String> words = new LinkedHashSet<>();
		for (String word : name.toLowerCase(Locale.ROOT).split("[^a-z]+")) {
			if (word.length() < 3 || FILLER.contains(word)) continue;
			boolean alias = false;
			for (Map.Entry<Category, List<String>> e : ALIASES.entrySet()) {
				if (e.getValue().contains(word)) {
					categories.add(e.getKey());
					alias = true;
				}
			}
			if (alias) continue;
			// Try the word as written, then as a singular: "torches", "diamonds", "berries".
			List<String> forms = new java.util.ArrayList<>();
			forms.add(word);
			if (word.endsWith("ies")) forms.add(word.substring(0, word.length() - 3) + "y");
			if (word.endsWith("es")) forms.add(word.substring(0, word.length() - 2));
			if (word.endsWith("s")) forms.add(word.substring(0, word.length() - 1));
			for (String form : forms) {
				if (allIds.stream().anyMatch(id -> matches(id, form))) {
					words.add(form);
					break;
				}
			}
		}
		return categories.isEmpty() && words.isEmpty() ? null : new Label(categories, words);
	}

	/** "diamond" covers the gem, its blocks and ores, but not diamond swords. "sword" covers every sword. */
	private static boolean matches(String id, String w) {
		if (id.equals(w) || id.endsWith("_" + w)) return true;
		if (w.equals("netherite") && id.equals("ancient_debris")) return true;
		for (String form : new String[] {w + "_block", w + "_ore", "deepslate_" + w + "_ore", "nether_" + w + "_ore",
				"raw_" + w, "raw_" + w + "_block", w + "_ingot", w + "_nugget", w + "_scrap", w + "_shard", w + "_lazuli"}) {
			if (id.equals(form)) return true;
		}
		return false;
	}

	/** 2 = named item, 1 = named category, 0 = does not belong. */
	public int rank(String id, Category category) {
		if (words.stream().anyMatch(w -> matches(id, w))) return 2;
		return categories.contains(category) ? 1 : 0;
	}

	public String describe() {
		List<String> parts = new java.util.ArrayList<>(words);
		categories.forEach(c -> parts.add(c.label.toLowerCase(Locale.ROOT)));
		return String.join(", ", parts);
	}
}
