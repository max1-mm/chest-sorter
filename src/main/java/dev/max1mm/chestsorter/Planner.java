package dev.max1mm.chestsorter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pure sorting logic (no Minecraft classes). Every click is a plain left click. */
public final class Planner {
	/** One distinct item (same id and same components). pinned items are never touched. */
	public record Kind(int key, String order, String id, Category category, int max, boolean pinned) {}

	public record Stack(Kind kind, int count) {}

	/** A slot: in the open container, or in the player's spare slots. */
	public record Ref(boolean spare, int index) {}

	/** A container as last seen. Empty slots are null. */
	public static final class Box {
		public final boolean shulker;
		public final List<Stack> slots;
		public Label label; // null unless this is a named shulker box
		public boolean ender;
		public boolean sourceOnly; // hoppers, droppers, dispensers: emptied, never filled
		final Map<Category, Integer> quota = new LinkedHashMap<>();

		public Box(boolean shulker, List<Stack> slots) {
			this.shulker = shulker;
			this.slots = slots;
		}

		boolean accepts(Category c) {
			return !sourceOnly && !(shulker && c == Category.SHULKERS);
		}

		int rank(Kind k) {
			return label == null ? 0 : label.rank(k.id(), k.category());
		}

		boolean hasRoomFor(Kind k) {
			return accepts(k.category()) && slots.stream().anyMatch(s -> s == null
					|| s.kind().key() == k.key() && s.count() < k.max());
		}

		int capacity() {
			return sourceOnly ? 0 : (int) slots.stream().filter(s -> s == null || !s.kind().pinned()).count();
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
		int[] free = boxes.stream().mapToInt(Box::capacity).toArray();
		// Named boxes claim their items first, exact item names before category names.
		for (int rank = 2; rank >= 1; rank--) {
			for (int i = 0; i < boxes.size(); i++) {
				for (Map.Entry<Integer, Integer> e : totals.entrySet()) {
					Kind k = kinds.get(e.getKey());
					if (boxes.get(i).rank(k) != rank || !boxes.get(i).accepts(k.category())) continue;
					int slots = Math.min(free[i], (e.getValue() + k.max() - 1) / k.max());
					free[i] -= slots;
					e.setValue(Math.max(0, e.getValue() - slots * k.max()));
				}
			}
		}
		Map<Category, Integer> need = new java.util.EnumMap<>(Category.class);
		totals.forEach((key, total) -> {
			Kind k = kinds.get(key);
			if (total > 0) need.merge(k.category(), (total + k.max() - 1) / k.max(), Integer::sum);
		});
		boxes.forEach(b -> b.quota.clear());
		// Unnamed shulker boxes are filled to the brim first, valuables leading (categories are in priority order).
		List<Box> shulkers = boxes.stream().filter(b -> b.shulker && b.label == null).toList();
		assign(shulkers, need, false);
		// Any room still spare in a shulker box is open to every category.
		for (Box box : shulkers) {
			int left = box.capacity() - box.quota.values().stream().mapToInt(Integer::intValue).sum();
			if (left <= 0) continue;
			for (Category c : Category.values()) {
				if (box.accepts(c)) box.quota.merge(c, left, Integer::sum);
			}
		}
		// Whatever is left goes to the rest: a container per category if possible, otherwise back to back.
		List<Box> others = boxes.stream().filter(b -> !b.shulker && !b.sourceOnly).toList();
		if (!assign(others, new java.util.EnumMap<>(need), true)) {
			others.forEach(b -> b.quota.clear());
			assign(others, need, false);
		}
	}

	/** Hands out slots, reducing need as it goes. False if exclusive containers ran out. */
	private static boolean assign(List<Box> boxes, Map<Category, Integer> need, boolean exclusive) {
		int[] free = boxes.stream().mapToInt(Box::capacity).toArray();
		for (Map.Entry<Category, Integer> e : need.entrySet()) {
			// The ender chest takes valuables first and everything else last.
			boolean valuable = e.getKey() == Category.VALUABLES;
			List<Box> order = new ArrayList<>(boxes);
			order.sort(Comparator.comparing((Box b) -> b.ender != valuable));
			for (Box box : order) {
				int i = boxes.indexOf(box);
				int left = e.getValue();
				if (left <= 0) break;
				if (free[i] == 0 || !box.accepts(e.getKey())) continue;
				if (exclusive && !box.quota.isEmpty()) continue;
				int take = exclusive ? free[i] : Math.min(left, free[i]);
				box.quota.put(e.getKey(), take);
				free[i] -= take;
				e.setValue(Math.max(0, left - take));
			}
			if (e.getValue() > 0 && exclusive) return false;
		}
		return true;
	}

	/** The next group of clicks for this container, or null if there is nothing left to do here. */
	public static List<Ref> next(List<Box> boxes, Box box, List<Stack> spare, boolean relaxed) {
		List<Stack> slots = box.slots;
		if (box.sourceOnly) {
			// Only take things out, and only as much as there is somewhere to put.
			int hole = spare.indexOf(null);
			long carried = spare.stream().filter(s -> s != null).count();
			for (int i = 0; hole >= 0 && i < slots.size(); i++) {
				Stack s = slots.get(i);
				if (s == null || s.kind().pinned()) continue;
				long empty = boxes.stream().filter(b -> b.accepts(s.kind().category()))
						.flatMap(b -> b.slots.stream()).filter(t -> t == null).count();
				int partial = boxes.stream().filter(b -> b.accepts(s.kind().category())).flatMap(b -> b.slots.stream())
						.filter(t -> t != null && t.kind().key() == s.kind().key())
						.mapToInt(t -> t.kind().max() - t.count()).sum();
				if (empty > carried || carried == 0 && partial >= s.count()) return move(cont(i), spare(hole));
			}
			return null;
		}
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
			if (claimedElsewhere(boxes, box, s.kind()) || toppedUpElsewhere(boxes, box, s.kind())) {
				misplaced.add(i);
			} else if (box.label != null) {
				if (!relaxed && box.rank(s.kind()) == 0) misplaced.add(i);
			} else {
				int count = used.merge(c, 1, Integer::sum);
				boolean homeless = boxes.stream().noneMatch(b -> b.quota.containsKey(c));
				if (!relaxed && !homeless && count > box.quota.getOrDefault(c, 0)) misplaced.add(i);
			}
		}
		// 2. Put in what belongs here.
		for (int k = 0; k < spare.size(); k++) {
			Stack s = spare.get(k);
			if (s == null || !box.accepts(s.kind().category())) continue;
			Category c = s.kind().category();
			if (claimedElsewhere(boxes, box, s.kind()) || toppedUpElsewhere(boxes, box, s.kind())) continue;
			boolean matches = box.rank(s.kind()) > 0;
			if (box.label == null) {
				if (!relaxed && !box.quota.containsKey(c)) continue;
			} else if (!matches) {
				// A named box only takes other things as a last resort, when nothing else has a free slot.
				if (!relaxed || boxes.stream().anyMatch(b -> b.label == null && b.accepts(c) && b.slots.contains(null))) continue;
			}
			for (int i = 0; i < slots.size(); i++) {
				Stack t = slots.get(i);
				if (t != null && t.kind().key() == s.kind().key() && t.count() < t.kind().max()) {
					return move(spare(k), cont(i));
				}
			}
			if (!relaxed && box.label == null && used.getOrDefault(c, 0) >= box.quota.get(c)) continue;
			int empty = slots.indexOf(null);
			if (empty >= 0) return move(spare(k), cont(empty));
			for (int i : misplaced) {
				if (slots.get(i).kind().key() != s.kind().key()) return move(spare(k), cont(i));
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

	/** True if a named box that suits this item better still has room for it. */
	private static boolean claimedElsewhere(List<Box> boxes, Box here, Kind k) {
		int mine = here.rank(k);
		return boxes.stream().anyMatch(b -> b != here && b.rank(k) > mine && b.hasRoomFor(k));
	}

	/** True if an unnamed shulker box still has space meant for this item, so it should move there. */
	private static boolean toppedUpElsewhere(List<Box> boxes, Box here, Kind k) {
		boolean hereIsShulker = here.shulker && here.label == null;
		if (here.rank(k) > 0) return false;
		for (Box b : boxes) {
			if (b == here) {
				if (hereIsShulker) return false; // only earlier shulker boxes take from later ones
				continue;
			}
			if (!b.shulker || b.label != null || !b.quota.containsKey(k.category())) continue;
			long used = b.slots.stream().filter(s -> s != null && !s.kind().pinned()
					&& s.kind().category() == k.category()).count();
			boolean freeSlot = used < b.quota.get(k.category()) && b.slots.contains(null);
			if (freeSlot || b.slots.stream().anyMatch(s -> s != null && s.kind().key() == k.key() && s.count() < k.max())) {
				return true;
			}
		}
		return false;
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
