package dev.max1mm.chestsorter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Opens containers one at a time and carries out what Planner asks for, using ordinary clicks. */
final class SortSession {
	// Raise these if a laggy server keeps undoing moves.
	private static final int CLICK_DELAY = 2;
	private static final int CLOSE_DELAY = 5;
	private static final int OPEN_TIMEOUT = 60;
	private static final int MAX_PASSES = 30;

	private enum State { IDLE, OPEN, WAIT, ACT }

	private static final class Target {
		final BlockPos pos;
		final BlockPos other; // second half of a double chest, or null
		final boolean shulker;
		boolean ender, machine;
		int single = 27;
		Planner.Box box;

		Target(BlockPos pos, BlockPos other, boolean shulker) {
			this.pos = pos;
			this.other = other;
			this.shulker = shulker;
		}

		int size() {
			return other == null ? single : 54;
		}
	}

	private State state = State.IDLE;
	private LocalPlayer owner;
	private final List<Target> targets = new ArrayList<>();
	private final List<String> skipped = new ArrayList<>(); // storage that couldn't be opened
	private final List<Integer> spareSlots = new ArrayList<>(); // offsets into the 36 player slots of a container menu
	private final List<ItemStack> prototypes = new ArrayList<>();
	private AbstractContainerMenu menu;
	private boolean spareKnown, surveying, relaxed, visitedThisPass;
	private int index, wait, age, passes, menuWaited;

	void tick(Minecraft client, boolean pressed, boolean pressedEverything) {
		if (state == State.IDLE) {
			if ((pressed || pressedEverything) && client.player != null && client.gui.screen() == null) {
				start(client, pressedEverything);
			}
			return;
		}
		LocalPlayer player = client.player;
		if (player == null || player != owner || !player.isAlive()) {
			state = State.IDLE;
			return;
		}
		age++;
		if ((pressed || pressedEverything) && age > 20) {
			stop(client, "Sorting cancelled.");
			return;
		}
		if (client.gui.screen() != null && !(client.gui.screen() instanceof AbstractContainerScreen<?>)) {
			stop(client, "Sorting cancelled.");
			return;
		}
		if (wait > 0) {
			wait--;
			return;
		}
		switch (state) {
			case OPEN -> open(client);
			case WAIT -> await(client);
			case ACT -> act(client);
			default -> { }
		}
	}

	private void start(Minecraft client, boolean everything) {
		LocalPlayer player = client.player;
		if (player.isSpectator() || player.isShiftKeyDown()) {
			say(player, "Stop sneaking (and leave spectator mode) first.");
			return;
		}
		targets.clear();
		spareSlots.clear();
		prototypes.clear();
		skipped.clear();
		scan(client, everything);
		if (targets.isEmpty()) {
			say(player, "No storage in reach.");
			return;
		}
		owner = player;
		state = State.OPEN;
		spareKnown = false;
		surveying = true;
		relaxed = false;
		visitedThisPass = false;
		index = wait = age = passes = 0;
		say(player, "Checking " + targets.size() + " containers. Press Esc to stop.");
	}

	private void scan(Minecraft client, boolean everything) {
		LocalPlayer player = client.player;
		int r = (int) Math.ceil(player.blockInteractionRange()) + 1;
		BlockPos centre = BlockPos.containing(player.getEyePosition());
		List<BlockPos> taken = new ArrayList<>();
		boolean enderFound = false;
		for (BlockPos p : BlockPos.betweenClosed(centre.offset(-r, -r, -r), centre.offset(r, r, r))) {
			BlockPos pos = p.immutable();
			if (taken.contains(pos)) continue;
			BlockState block = client.level.getBlockState(pos);
			boolean chest = block.getBlock() instanceof ChestBlock;
			boolean shulker = block.getBlock() instanceof ShulkerBoxBlock;
			boolean ender = block.getBlock() instanceof EnderChestBlock;
			boolean hopper = block.getBlock() instanceof HopperBlock;
			boolean machine = hopper || block.getBlock() instanceof DispenserBlock; // droppers are dispensers too
			if (!chest && !shulker && !ender && !(machine && everything)
					&& !(block.getBlock() instanceof BarrelBlock)) continue;
			if (ender && enderFound) continue; // every ender chest holds the same things
			BlockPos other = null;
			if (chest && block.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
				Direction facing = block.getValue(ChestBlock.FACING);
				other = pos.relative(block.getValue(ChestBlock.TYPE) == ChestType.LEFT
						? facing.getClockWise() : facing.getCounterClockWise());
			}
			boolean inReach = player.isWithinBlockInteractionRange(pos, 0.0)
					|| other != null && player.isWithinBlockInteractionRange(other, 0.0);
			if (!inReach) continue;
			taken.add(pos);
			if (other != null) taken.add(other);
			if (hit(client, pos) == null && (other == null || hit(client, other) == null)) {
				skipped.add(where(pos) + " (hidden)");
				continue;
			}
			Target target = new Target(pos, other, shulker);
			target.ender = ender;
			target.machine = machine;
			if (machine) target.single = hopper ? 5 : 9;
			enderFound |= ender;
			targets.add(target);
		}
		// Top to bottom, then across, so each category ends up in neighbouring containers.
		// Shulker boxes are handled first.
		targets.sort(Comparator.<Target, Boolean>comparing(t -> !t.shulker)
				.thenComparingInt(t -> -t.pos.getY())
				.thenComparingInt(t -> t.pos.getX())
				.thenComparingInt(t -> t.pos.getZ()));
	}

	/** A click on this block that the player could really make: in reach and not hidden. */
	private BlockHitResult hit(Minecraft client, BlockPos pos) {
		LocalPlayer player = client.player;
		if (!player.isWithinBlockInteractionRange(pos, 0.0)) return null;
		Vec3 eye = player.getEyePosition();
		Vec3 centre = Vec3.atCenterOf(pos);
		List<Vec3> points = new ArrayList<>();
		points.add(centre);
		for (Direction d : Direction.values()) {
			points.add(centre.add(d.getStepX() * 0.3, d.getStepY() * 0.3, d.getStepZ() * 0.3));
		}
		for (Vec3 point : points) {
			BlockHitResult result = client.level.clip(new ClipContext(eye, point,
					ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
			if (result.getType() == HitResult.Type.BLOCK && result.getBlockPos().equals(pos)) return result;
		}
		// In your own world, chests behind other blocks are opened too. Servers may see that as cheating.
		if (client.getSingleplayerServer() != null && player.isWithinBlockInteractionRange(pos, 0.0)) {
			return new BlockHitResult(centre, Direction.UP, pos, false);
		}
		return null;
	}

	private static String where(BlockPos pos) {
		return pos.getX() + " " + pos.getY() + " " + pos.getZ();
	}

	private void open(Minecraft client) {
		LocalPlayer player = client.player;
		if (surveying) {
			if (index >= targets.size()) {
				if (targets.isEmpty()) {
					stop(client, "Couldn't open any containers.");
					return;
				}
				surveying = false;
				index = 0;
				Planner.allocate(boxes());
				say(player, "Sorting. Press Esc to stop.");
				return;
			}
		} else {
			if (index >= targets.size()) {
				endPass(client);
				return;
			}
			if (Planner.next(boxes(), targets.get(index).box, spare(player), relaxed) == null) {
				index++;
				return;
			}
		}
		Target target = targets.get(index);
		BlockHitResult click = hit(client, target.pos);
		if (click == null && target.other != null) click = hit(client, target.other);
		if (click == null) {
			stop(client, "You moved out of reach of a container.");
			return;
		}
		client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, click);
		state = State.WAIT;
		wait = 1;
		menuWaited = 0;
	}

	private void await(Minecraft client) {
		LocalPlayer player = client.player;
		AbstractContainerMenu current = player.containerMenu;
		Target target = targets.get(index);
		// The state id stays 0 until the server has sent the contents.
		if ((current instanceof ChestMenu || current instanceof ShulkerBoxMenu
				|| current instanceof HopperMenu || current instanceof DispenserMenu)
				&& client.gui.screen() instanceof AbstractContainerScreen<?>
				&& current.getStateId() != 0 && current.slots.size() == target.size() + 36) {
			menu = current;
			state = State.ACT;
			wait = CLICK_DELAY;
			return;
		}
		if (++menuWaited < OPEN_TIMEOUT) return;
		// Blocked, locked or protected: leave it out.
		if (current != player.inventoryMenu) player.closeContainer();
		targets.remove(index);
		skipped.add(where(target.pos) + " (blocked or locked)");
		if (!surveying) Planner.allocate(boxes());
		state = State.OPEN;
		wait = CLOSE_DELAY;
	}

	private void act(Minecraft client) {
		LocalPlayer player = client.player;
		if (player.containerMenu != menu) {
			stop(client, "Sorting cancelled.");
			return;
		}
		Target target = targets.get(index);
		int size = target.size();
		if (!spareKnown) {
			for (int i = 0; i < 36; i++) {
				if (menu.slots.get(size + i).getItem().isEmpty()) spareSlots.add(i);
			}
			spareKnown = true;
			if (spareSlots.isEmpty()) {
				stop(client, "Your inventory is full. Free some slots and try again.");
				return;
			}
		}
		List<Planner.Stack> contents = new ArrayList<>();
		for (int i = 0; i < size; i++) contents.add(model(menu.slots.get(i).getItem()));
		if (target.box == null) {
			target.box = new Planner.Box(target.shulker, contents);
			target.box.ender = target.ender;
			target.box.sourceOnly = target.machine;
			if (target.shulker && !readName(client, target)) {
				// Named, but not something we understand: leave that box completely alone.
				targets.remove(index);
				player.closeContainer();
				state = State.OPEN;
				wait = CLOSE_DELAY;
				return;
			}
		} else {
			target.box.slots.clear();
			target.box.slots.addAll(contents);
		}
		if (!surveying) {
			List<Planner.Ref> clicks = Planner.next(boxes(), target.box, spare(player), relaxed);
			if (clicks != null) {
				for (Planner.Ref ref : clicks) {
					int slot = ref.spare() ? size + spareSlots.get(ref.index()) : ref.index();
					client.gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.PICKUP, player);
				}
				visitedThisPass = true;
				wait = CLICK_DELAY;
				return;
			}
		}
		player.closeContainer();
		index++;
		state = State.OPEN;
		wait = CLOSE_DELAY;
	}

	/** The server sends a shulker box's custom name as the title of its screen. */
	private boolean readName(Minecraft client, Target target) {
		String title = client.gui.screen().getTitle().getString();
		if (title.equals(Component.translatable("container.shulkerBox").getString())) return true;
		target.box.label = Label.parse(title, BuiltInRegistries.ITEM.keySet().stream().map(id -> id.getPath()).toList());
		client.player.sendSystemMessage(Component.literal("\"" + title + "\": "
				+ (target.box.label == null ? "name not recognised, leaving it alone" : "for " + target.box.label.describe())));
		return target.box.label != null;
	}

	private void endPass(Minecraft client) {
		LocalPlayer player = client.player;
		boolean holding = spare(player).stream().anyMatch(s -> s != null);
		if (!visitedThisPass) {
			if (holding && !relaxed) {
				relaxed = true;
			} else {
				report(player);
				stop(client, holding ? "Done, but some items didn't fit and are in your inventory." : "Sorting done.");
				return;
			}
		}
		if (++passes >= MAX_PASSES) {
			stop(client, "Gave up: the server may be undoing moves. Check your inventory.");
			return;
		}
		visitedThisPass = false;
		index = 0;
	}

	private void report(LocalPlayer player) {
		for (Category category : Category.values()) {
			StringBuilder places = new StringBuilder();
			for (Target t : targets) {
				if (t.box.slots.stream().anyMatch(s -> s != null && s.kind().category() == category)) {
					places.append(places.isEmpty() ? "" : ", ").append(where(t.pos));
				}
			}
			if (!places.isEmpty()) player.sendSystemMessage(Component.literal(category.label + ": " + places));
		}
		if (!skipped.isEmpty()) {
			player.sendSystemMessage(Component.literal("Couldn't open: " + String.join(", ", skipped)));
		}
	}

	private void stop(Minecraft client, String message) {
		LocalPlayer player = client.player;
		if (state == State.WAIT || state == State.ACT) {
			if (player.containerMenu != player.inventoryMenu) player.closeContainer();
		}
		state = State.IDLE;
		player.sendSystemMessage(Component.literal("[Chest Sorter] " + message));
	}

	private static void say(LocalPlayer player, String message) {
		player.sendOverlayMessage(Component.literal(message));
	}

	private List<Planner.Box> boxes() {
		return targets.stream().map(t -> t.box).filter(b -> b != null).toList();
	}

	private List<Planner.Stack> spare(LocalPlayer player) {
		List<Planner.Stack> list = new ArrayList<>();
		for (int offset : spareSlots) {
			// Container menus list the 27 main slots first, then the hotbar.
			list.add(model(player.getInventory().getItem(offset < 27 ? offset + 9 : offset - 27)));
		}
		return list;
	}

	private Planner.Stack model(ItemStack stack) {
		if (stack.isEmpty()) return null;
		int key = 0;
		while (key < prototypes.size() && !ItemStack.isSameItemSameComponents(prototypes.get(key), stack)) key++;
		if (key == prototypes.size()) prototypes.add(stack.copy());
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		boolean shulkerItem = stack.getItem() instanceof BlockItem item && item.getBlock() instanceof ShulkerBoxBlock;
		Category category = shulkerItem ? Category.SHULKERS : Category.classify(id,
				stack.has(DataComponents.FOOD), stack.isDamageableItem(),
				stack.is(ItemTags.LOGS) || stack.is(ItemTags.PLANKS));
		// Left-clicking a bundle puts items inside it, so bundles stay where they are.
		boolean pinned = stack.has(DataComponents.BUNDLE_CONTENTS);
		Planner.Kind kind = new Planner.Kind(key, id + stack.getComponentsPatch(), id, category, stack.getMaxStackSize(), pinned);
		return new Planner.Stack(kind, stack.getCount());
	}
}
