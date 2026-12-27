package dev.max1mm.chestsorter;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.KeyMapping;
import net.minecraft.resources.Identifier;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

public class ChestSorterClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		KeyMapping.Category category = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("chestsorter", "main"));
		KeyMapping key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.chestsorter.sort", InputConstants.Type.KEYBOARD, InputConstants.KEY_J, category));
		KeyMapping everythingKey = KeyMappingHelper.registerKeyMapping(new KeyMapping(
				"key.chestsorter.sort_everything", InputConstants.Type.KEYBOARD, InputConstants.KEY_K, category));
		SortSession session = new SortSession();

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			boolean pressed = false;
			while (key.consumeClick()) pressed = true;
			boolean pressedEverything = false;
			while (everythingKey.consumeClick()) pressedEverything = true;
			session.tick(client, pressed, pressedEverything);
		});
	}
}
