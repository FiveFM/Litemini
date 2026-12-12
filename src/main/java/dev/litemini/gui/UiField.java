package dev.litemini.gui;

import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/** A text field in the menu's own style. */
class UiField extends EditBox {
	UiField(Component name) {
		super(Minecraft.getInstance().font, 0, 0, 0, 0, name);
		setTextColor(Theme.TEXT);
		setTextColorUneditable(Theme.DISABLED);
		setTextShadow(false);
		setMaxLength(200);
	}

	UiField hint(Component text) {
		setHint(text.copy().withStyle(Style.EMPTY.withColor(Theme.DISABLED)));
		return this;
	}

	/** The original would draw its own border; the space for it stays. */
	@Override
	public boolean isBordered() {
		return false;
	}

	@Override
	public int getInnerWidth() {
		return width - 8;
	}

	@Override
	public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		if (isFocused()) {
			Theme.roundRect(graphics, getX() - 1, getY() - 1, width + 2, height + 2, 5, Theme.ACCENT);
		}

		Theme.roundRect(graphics, getX(), getY(), width, height, 4, isFocused() || isHovered() ? 0xFF0B0E12 : Theme.SUNKEN);
		super.extractWidgetRenderState(graphics, mouseX, mouseY, delta);
	}

	/** A whole number that can also be changed with the scroll wheel. Shows outside changes right away. */
	static final class Number extends UiField {
		private final IntSupplier value;
		private final IntConsumer change;
		private final BooleanSupplier editable;
		private int shown;
		private boolean updating;

		Number(Component name, IntSupplier value, IntConsumer change, BooleanSupplier editable) {
			super(name);
			this.value = value;
			this.change = change;
			this.editable = editable;
			show(value.getAsInt());
			setEditable(editable.getAsBoolean());
			setResponder(this::typed);
		}

		private void show(int number) {
			updating = true;
			shown = number;
			setValue(Integer.toString(number));
			moveCursorToStart(false);
			updating = false;
		}

		private void typed(String text) {
			Integer number = parse(text);
			setTextColor(number == null ? Theme.BAD : Theme.TEXT);

			if (!updating && number != null) {
				change.accept(number);
				// A number out of range is used as far as it goes, but the text is left alone while it is typed.
				shown = value.getAsInt();
			}
		}

		private static @Nullable Integer parse(String text) {
			try {
				int number = Integer.parseInt(text.strip());
				return Math.abs((long) number) <= 30_000_000 ? number : null;
			} catch (NumberFormatException e) {
				return null;
			}
		}

		void step(int by) {
			change.accept(value.getAsInt() + by * (Minecraft.getInstance().hasShiftDown() ? 10 : 1));
		}

		@Override
		public void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
			setEditable(editable.getAsBoolean());

			if (value.getAsInt() != shown) {
				show(value.getAsInt());
			}

			super.extractWidgetRenderState(graphics, mouseX, mouseY, delta);
		}

		@Override
		public void setFocused(boolean focused) {
			super.setFocused(focused);

			if (!focused && value != null) {
				// Half-typed input like a lone minus sign goes back to the real value.
				show(value.getAsInt());
			}
		}

		@Override
		public boolean charTyped(CharacterEvent event) {
			return (Character.isDigit(event.codepoint()) || event.codepoint() == '-') && super.charTyped(event);
		}

		@Override
		public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
			if (isMouseOver(mouseX, mouseY) && editable.getAsBoolean() && scrollY != 0) {
				step(scrollY > 0 ? 1 : -1);
				return true;
			}

			return false;
		}
	}
}
