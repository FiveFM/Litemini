package dev.litemini.gui;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/** A scrolling list of rows. Only the rows in view are drawn, so it can be as long as it likes. */
final class UiList<T> extends AbstractWidget {
	private static final int SCROLLBAR_WIDTH = 3;

	/**
	 * @param icon   drawn in front of the text unless empty
	 * @param detail small text under the title, or null for a one-line row
	 * @param value  shown at the end of the row
	 */
	record Row(ItemStack icon, String title, @Nullable String detail, String value, int valueColor) {
		Row(String title, @Nullable String detail) {
			this(ItemStack.EMPTY, title, detail, "", Theme.QUIET);
		}
	}

	private final int rowHeight;
	private final Function<T, Row> describe;
	private @Nullable Consumer<T> onPick;
	private @Nullable Function<T, Component> tooltip;
	private List<T> entries = List.of();
	private double scroll;
	private int focusedRow;
	private boolean draggingBar;

	UiList(Component name, int rowHeight, Function<T, Row> describe) {
		super(0, 0, 0, 0, name);
		this.rowHeight = rowHeight;
		this.describe = describe;
	}

	UiList<T> onPick(Consumer<T> onPick) {
		this.onPick = onPick;
		return this;
	}

	UiList<T> tooltip(Function<T, Component> tooltip) {
		this.tooltip = tooltip;
		return this;
	}

	void setEntries(List<T> entries) {
		this.entries = entries;
		focusedRow = Math.clamp(focusedRow, 0, Math.max(0, entries.size() - 1));
		scrollTo(scroll);
	}

	double scroll() {
		return scroll;
	}

	void scrollTo(double position) {
		scroll = Math.clamp(position, 0, maxScroll());
	}

	private int maxScroll() {
		return Math.max(0, entries.size() * rowHeight - height);
	}

	private int rowAt(double mouseX, double mouseY) {
		if (!isMouseOver(mouseX, mouseY) || overBar(mouseX)) {
			return -1;
		}

		int row = (int) ((mouseY - getY() + scroll) / rowHeight);
		return row < entries.size() ? row : -1;
	}

	private boolean overBar(double mouseX) {
		return maxScroll() > 0 && mouseX >= getRight() - SCROLLBAR_WIDTH - 2;
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		scrollTo(scroll);
		int hovered = rowAt(mouseX, mouseY);
		int rowWidth = width - (maxScroll() > 0 ? SCROLLBAR_WIDTH + 3 : 0);
		graphics.enableScissor(getX(), getY(), getRight(), getBottom());

		for (int i = (int) scroll / rowHeight; i < entries.size() && i * rowHeight - scroll < height; i++) {
			int y = getY() + (int) (i * rowHeight - scroll);
			boolean lit = i == hovered || isFocused() && i == focusedRow;

			if (lit && onPick != null) {
				Theme.roundRect(graphics, getX(), y, rowWidth, rowHeight - 1, 4, Theme.RAISED);
			}

			drawRow(graphics, describe.apply(entries.get(i)), getX() + 4, y, rowWidth - 8);
		}

		graphics.disableScissor();

		if (maxScroll() > 0) {
			int barHeight = Math.max(12, height * height / (entries.size() * rowHeight));
			int barY = getY() + (int) ((height - barHeight) * scroll / maxScroll());
			Theme.roundRect(graphics, getRight() - SCROLLBAR_WIDTH, barY, SCROLLBAR_WIDTH, barHeight, 1, draggingBar ? Theme.QUIET : Theme.DISABLED);
		}

		if (hovered >= 0) {
			if (onPick != null) {
				handleCursor(graphics);
			}

			if (tooltip != null) {
				graphics.setTooltipForNextFrame(Minecraft.getInstance().font, Minecraft.getInstance().font.split(tooltip.apply(entries.get(hovered)), 200), mouseX, mouseY);
			}
		}
	}

	private void drawRow(GuiGraphicsExtractor graphics, Row row, int x, int y, int rowWidth) {
		int textX = x;

		if (!row.icon.isEmpty()) {
			graphics.fakeItem(row.icon, x, y + (rowHeight - 17) / 2);
			textX += 20;
		}

		int valueWidth = Minecraft.getInstance().font.width(row.value);
		int textWidth = x + rowWidth - textX - (valueWidth == 0 ? 0 : valueWidth + 6);
		int titleY = y + (rowHeight - 1 - (row.detail == null ? 8 : 18)) / 2;
		Theme.text(graphics, row.title, textX, titleY, textWidth, Theme.TEXT);

		if (row.detail != null) {
			Theme.text(graphics, row.detail, textX, titleY + 10, textWidth, Theme.QUIET);
		}

		Theme.text(graphics, row.value, x + rowWidth - valueWidth, y + (rowHeight - 9) / 2, valueWidth, row.valueColor);
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		draggingBar = overBar(event.x());
		int row = rowAt(event.x(), event.y());

		if (row >= 0 && onPick != null) {
			focusedRow = row;
			onPick.accept(entries.get(row));
		}
	}

	@Override
	protected void onDrag(MouseButtonEvent event, double dx, double dy) {
		if (draggingBar) {
			int barHeight = Math.max(12, height * height / Math.max(1, entries.size() * rowHeight));
			scrollTo(scroll + dy * maxScroll() / Math.max(1, height - barHeight));
		}
	}

	@Override
	public void onRelease(MouseButtonEvent event) {
		draggingBar = false;
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (isMouseOver(mouseX, mouseY) && maxScroll() > 0) {
			scrollTo(scroll - scrollY * rowHeight * 2);
			return true;
		}

		return false;
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (entries.isEmpty() || onPick == null) {
			return false;
		}

		if (event.isSelection()) {
			onPick.accept(entries.get(focusedRow));
			return true;
		}

		int next = focusedRow + (event.isDown() ? 1 : event.isUp() ? -1 : 0);

		if (next == focusedRow || next < 0 || next >= entries.size()) {
			return false;
		}

		focusedRow = next;
		scrollTo(Math.clamp(scroll, (next + 1) * rowHeight - height, next * rowHeight));
		return true;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		output.add(NarratedElementType.TITLE, getMessage());

		if (focusedRow < entries.size()) {
			Row row = describe.apply(entries.get(focusedRow));
			output.add(NarratedElementType.HINT, row.title + " " + row.value);
		}
	}
}
