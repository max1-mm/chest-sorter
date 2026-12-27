package dev.max1mm.chestsorter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure sorting logic (no Minecraft classes). Every click is a plain left click. */
public final class Planner {
	/** One distinct item (same id and same components). pinned items are never touched. */
	public record Kind(int key, String order, Category category, int max, boolean pinned) {}

	public record Stack(Kind kind, int count) {}

	/** A slot: in the open container, or in the player's spare slots. */
	public record Ref(boolean spare, int index) {}

	/** A container as last seen. Empty slots are null. */
	public static final class Box {
		public final boolean shulker;
		public final List<Stack> slots;
		final Map<Category, Integer> quota = new LinkedHashMap<>();

		public Box(boolean shulker, List<Stack> slots) {
			this.shulker = shulker;
			this.slots = slots;
		}

		boolean accepts(Category c) {
			return !(shulker && c == Category.SHULKERS);
		}

		int capacity() {
			return (int) slots.stream().filter(s -> s == null || !s.kind().pinned()).count();
		}
	}

	/** Decides which categories live in which container. */
	public static void allocate(List<Box> boxes) {
		Map<Integer, Integer> totals = new LinkedHashMap<>();
		Map<Integer, Kind> kinds = new LinkedHashMap<>();
		for (Box box : boxes) {
			for (Stack s : box.slots) {
				if (s == null || s.kind().pinned()) continue;
				totals.merge(s.kind().key(), s.count(), Integer::sum);
				kinds.put(s.kind().key(), s.kind());
			}
		}
		Map<Category, Integer> need = new java.util.EnumMap<>(Category.class);
		totals.forEach((key, total) -> {
			Kind k = kinds.get(key);
			need.merge(k.category(), (total + k.max() - 1) / k.max(), Integer::sum);
		});
		// First choice: every category gets containers to itself. Otherwise pack them back to back.
		if (!assign(boxes, need, true)) assign(boxes, need, false);
	}

	private static boolean assign(List<Box> boxes, Map<Category, Integer> need, boolean exclusive) {
		boxes.forEach(b -> b.quota.clear());
		int[] free = boxes.stream().mapToInt(Box::capacity).toArray();
		for (Map.Entry<Category, Integer> e : need.entrySet()) {
			int left = e.getValue();
			for (int i = 0; i < boxes.size() && left > 0; i++) {
				Box box = boxes.get(i);
				if (free[i] == 0 || !box.accepts(e.getKey())) continue;
				if (exclusive && !box.quota.isEmpty()) continue;
				int take = exclusive ? free[i] : Math.min(left, free[i]);
				box.quota.put(e.getKey(), take);
				free[i] -= take;
				left -= take;
			}
			if (left > 0 && exclusive) return false;
		}
		return true;
	}

	/** The next group of clicks for this container, or null if there is nothing left to do here. */
	public static List<Ref> next(List<Box> boxes, Box box, List<Stack> spare, boolean relaxed) {
		List<Stack> slots = box.slots;
		// 1. Merge partial stacks.
		for (int i = 0; i < slots.size(); i++) {
			Stack a = slots.get(i);
			if (a == null || a.kind().pinned() || a.count() >= a.kind().max()) continue;
			for (int j = i + 1; j < slots.size(); j++) {
				Stack b = slots.get(j);
				if (b != null && b.kind().key() == a.kind().key()) return move(cont(j), cont(i));
			}
		}
		Map<Category, Integer> used = new java.util.EnumMap<>(Category.class);
		List<Integer> misplaced = new ArrayList<>();
		for (int i = 0; i < slots.size(); i++) {
			Stack s = slots.get(i);
			if (s == null || s.kind().pinned()) continue;
			Category c = s.kind().category();
			int count = used.merge(c, 1, Integer::sum);
			boolean homeless = boxes.stream().noneMatch(b -> b.quota.containsKey(c));
			if (!relaxed && !homeless && count > box.quota.getOrDefault(c, 0)) misplaced.add(i);
		}
		// 2. Put in what belongs here.
		for (int k = 0; k < spare.size(); k++) {
			Stack s = spare.get(k);
			if (s == null || !box.accepts(s.kind().category())) continue;
			Category c = s.kind().category();
			if (!relaxed && !box.quota.containsKey(c)) continue;
			for (int i = 0; i < slots.size(); i++) {
				Stack t = slots.get(i);
				if (t != null && t.kind().key() == s.kind().key() && t.count() < t.kind().max()) {
					return move(spare(k), cont(i));
				}
			}
			if (!relaxed && used.getOrDefault(c, 0) >= box.quota.get(c)) continue;
			int empty = slots.indexOf(null);
			if (empty >= 0) return move(spare(k), cont(empty));
			for (int i : misplaced) {
				if (slots.get(i).kind().category() != c) return move(spare(k), cont(i));
			}
		}
		// 3. Take out what does not belong.
		if (!misplaced.isEmpty()) {
			int hole = spare.indexOf(null);
			if (hole >= 0) return move(cont(misplaced.get(misplaced.size() - 1)), spare(hole));
		}
		// 4. Order what is left: grouped by category, then by item, gaps at the end.
		List<Integer> positions = new ArrayList<>();
		List<Stack> wanted = new ArrayList<>();
		for (int i = 0; i < slots.size(); i++) {
			Stack s = slots.get(i);
			if (s != null && s.kind().pinned()) continue;
			positions.add(i);
			if (s != null) wanted.add(s);
		}
		wanted.sort(Comparator.<Stack, Category>comparing(s -> s.kind().category())
				.thenComparing(s -> s.kind().order())
				.thenComparingInt(s -> s.kind().key())
				.thenComparing(s -> -s.count()));
		for (int p = 0; p < wanted.size(); p++) {
			int at = positions.get(p);
			Stack want = wanted.get(p);
			if (same(slots.get(at), want)) continue;
			for (int q = p + 1; q < positions.size(); q++) {
				if (same(slots.get(positions.get(q)), want)) return move(cont(positions.get(q)), cont(at));
			}
		}
		return null;
	}

	private static boolean same(Stack a, Stack b) {
		return a != null && a.kind().key() == b.kind().key() && a.count() == b.count();
	}

	/** Pick up, put down, and put any leftover or swapped stack back where the first came from. */
	private static List<Ref> move(Ref from, Ref to) {
		return List.of(from, to, from);
	}

	private static Ref cont(int i) {
		return new Ref(false, i);
	}

	private static Ref spare(int i) {
		return new Ref(true, i);
	}
}
