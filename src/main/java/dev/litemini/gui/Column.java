package dev.litemini.gui;

import java.util.Arrays;
import java.util.function.Supplier;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.network.chat.Component;

/** Stacks the parts of a view from top to bottom. */
final class Column {
	private final LiteminiScreen screen;
	private final int x;
	private final int width;
	private final int bottom;
	private final boolean roomy;
	private final int control;
	private final int gap;
	private int y;
	private boolean filled;

	Column(LiteminiScreen screen, int x, int y, int width, int bottom) {
		this.screen = screen;
		this.x = x;
		this.y = y;
		this.width = width;
		this.bottom = bottom;
		this.roomy = bottom - y > 240;
		this.control = roomy ? 16 : 15;
		this.gap = roomy ? 3 : 2;
	}

	int x() {
		return x;
	}

	int y() {
		return y;
	}

	/** Where text goes to line up with the controls in the next row. */
	int textY() {
		return y + (control - 8) / 2;
	}

	int width() {
		return width;
	}

	/** The height of a button, field or switch. */
	int control() {
		return control;
	}

	/** Puts widgets next to each other, dividing the width by the given shares. */
	void row(int[] shares, AbstractWidget... widgets) {
		int total = 0;

		for (int share : shares) {
			total += share;
		}

		int room = width - gap * (widgets.length - 1);
		int used = 0;

		for (int i = 0; i < widgets.length; i++) {
			int from = room * used / total;
			used += shares[i];
			int to = room * used / total;
			widgets[i].setRectangle(to - from, control, x + from + gap * i, y);
			screen.add(widgets[i]);
		}

		y += control + gap;
	}

	void row(AbstractWidget... widgets) {
		int[] shares = new int[widgets.length];
		Arrays.fill(shares, 1);
		row(shares, widgets);
	}

	void label(Component text, int color) {
		draw(new UiLabel(() -> text, color, x, y, width, false));
		y += UiLabel.height(text, width) + gap;
	}

	/** One line whose text can change, with room for a second text at the end. */
	void line(Supplier<Component> text, int color, Supplier<Component> end, int endColor) {
		draw(new UiLabel(text, color, x, y, width, false));
		draw(new UiLabel(end, endColor, x, y, width, true));
		y += UiLabel.LINE;
	}

	void progress(Supplier<Float> share) {
		int barY = y;
		draw((graphics, mouseX, mouseY, delta) -> {
			float value = share.get();
			Theme.bar(graphics, x, barY, width, value, value >= 1 ? Theme.GOOD : Theme.ACCENT);
		});
		y += 3 + gap;
	}

	void draw(Renderable renderable) {
		screen.addDrawing(renderable);
	}

	void space(int height) {
		y += height;
	}

	/** Sets a group of controls apart, if the window is tall enough to afford it. */
	void section() {
		y += roomy ? 7 : 1;
	}

	/** Where the contents end: the bottom of the panel if something took all the room, otherwise as low as needed. */
	int end() {
		return filled ? bottom : Math.min(bottom, y - gap);
	}

	/** Takes all height that is left, apart from a number of control rows below it. */
	void fill(AbstractWidget widget, int rowsBelow) {
		int height = Math.max(20, bottom - y - rowsBelow * (control + gap));
		widget.setRectangle(width, height, x, y);
		screen.add(widget);
		y += height + gap;
		filled = true;
	}
}
