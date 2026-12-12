package dev.litemini.gui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import dev.litemini.Litemini;
import dev.litemini.placement.Placement;
import dev.litemini.tool.SchematicTool;

/** A small reminder of what the schematic tool does, only shown while holding it. */
public final class ToolHud {
	private static final int PADDING = 6;
	private static final int MARGIN = 6;

	private record Hint(Component input, Component effect) {
	}

	private ToolHud() {
	}

	public static void draw(GuiGraphicsExtractor graphics) {
		Minecraft minecraft = Minecraft.getInstance();
		Litemini mod = Litemini.get();

		if (minecraft.gui.screen() != null || !mod.tool().active(minecraft)) {
			return;
		}

		boolean placing = mod.tool().mode() == SchematicTool.Mode.PLACE;
		Placement placement = mod.placements().selected();
		boolean locked = placing && placement.locked();
		Component title = placing
			? View.text(locked ? "hud.place.locked" : "hud.place", Theme.shorten(placement.name(), 120))
			: View.text("hud.create");
		List<Hint> hints = new ArrayList<>();

		if (placing && !locked) {
			hints.add(hint("right_click", "hud.move"));
			hints.add(hint("alt_scroll", "hud.nudge"));
			hints.add(new Hint(mod.keys().rotate().getTranslatedKeyMessage(), View.text("hud.rotate")));
		} else if (!placing) {
			hints.add(hint("left_click", "create.corner_a"));
			hints.add(hint("right_click", "create.corner_b"));
		}

		if (placing && placement.oneLayer()) {
			Component keys = Component.empty().append(mod.keys().layerUp().getTranslatedKeyMessage()).append(" / ").append(mod.keys().layerDown().getTranslatedKeyMessage());
			hints.add(new Hint(keys, Component.translatable("litemini.layer", placement.layer(), placement.layers())));
		}

		hints.add(hint("ctrl_scroll", placing ? "hud.to_create" : "hud.to_place"));
		draw(graphics, minecraft.font, title, hints);
	}

	private static Hint hint(String input, String effect) {
		return new Hint(View.text("input." + input), View.text(effect));
	}

	private static void draw(GuiGraphicsExtractor graphics, Font font, Component title, List<Hint> hints) {
		int inputWidth = hints.stream().mapToInt(hint -> font.width(hint.input)).max().orElse(0) + 8;
		int width = Math.max(font.width(title), inputWidth + hints.stream().mapToInt(hint -> font.width(hint.effect)).max().orElse(0));
		int height = 12 + hints.size() * 11;
		int x = MARGIN + PADDING;
		int y = MARGIN + PADDING;
		Theme.roundRect(graphics, MARGIN, y - PADDING, width + 2 * PADDING, height + 2 * PADDING - 2, 6, 0xD9171B21);
		Theme.text(graphics, title, x, y, Theme.ACCENT);
		int lineY = y + 13;

		for (Hint hint : hints) {
			Theme.text(graphics, hint.input, x, lineY, Theme.TEXT);
			Theme.text(graphics, hint.effect, x + inputWidth, lineY, Theme.QUIET);
			lineY += 11;
		}
	}
}
