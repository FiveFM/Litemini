package dev.litemini;

import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

import net.minecraft.client.KeyMapping;

/** The keyboard shortcuts, which the player can change under Options > Controls. */
public final class Keys {
	private static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Litemini.id("main"));

	private final List<KeyMapping> all = new ArrayList<>();
	private final KeyMapping menu = register("menu", InputConstants.KEY_M);
	private final KeyMapping easyPlace = register("easy_place", InputConstants.KEY_N);
	private final KeyMapping rotate = register("rotate", InputConstants.KEY_R);
	private final KeyMapping hologram = register("hologram", InputConstants.KEY_H);
	private final KeyMapping layerUp = register("layer_up", InputConstants.KEY_PAGEUP);
	private final KeyMapping layerDown = register("layer_down", InputConstants.KEY_PAGEDOWN);
	private final KeyMapping browser = register("browser", InputConstants.UNKNOWN.getValue());

	private KeyMapping register(String name, int key) {
		KeyMapping mapping = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.litemini." + name, InputConstants.Type.KEYBOARD, key, CATEGORY));
		all.add(mapping);
		return mapping;
	}

	public List<KeyMapping> all() {
		return all;
	}

	public KeyMapping menu() {
		return menu;
	}

	public KeyMapping easyPlace() {
		return easyPlace;
	}

	public KeyMapping rotate() {
		return rotate;
	}

	public KeyMapping hologram() {
		return hologram;
	}

	public KeyMapping layerUp() {
		return layerUp;
	}

	public KeyMapping layerDown() {
		return layerDown;
	}

	public KeyMapping browser() {
		return browser;
	}
}
