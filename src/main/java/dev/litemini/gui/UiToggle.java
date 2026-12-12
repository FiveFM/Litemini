package dev.litemini.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** A label with an on/off switch at the end. The whole row can be clicked. */
final class UiToggle extends AbstractWidget {
	private static final int SWITCH_WIDTH = 20;
	private static final int SWITCH_HEIGHT = 10;

	private final BooleanSupplier value;
	private final Consumer<Boolean> change;

	UiToggle(Component label, BooleanSupplier value, Consumer<Boolean> change) {
		super(0, 0, 0, 0, label);
		this.value = value;
		this.change = change;
	}

	UiToggle tooltip(Component text) {
		setTooltip(Tooltip.create(text));
		return this;
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		boolean on = value.getAsBoolean();
		boolean lit = isHoveredOrFocused();
		Theme.text(graphics, getMessage().getString(), getX(), getY() + (height - 8) / 2, width - SWITCH_WIDTH - 6, Theme.TEXT);

		int x = getRight() - SWITCH_WIDTH;
		int y = getY() + (height - SWITCH_HEIGHT) / 2;
		Theme.roundRect(graphics, x, y, SWITCH_WIDTH, SWITCH_HEIGHT, 5, on ? lit ? Theme.ACCENT_HOVER : Theme.ACCENT : lit ? Theme.DISABLED : Theme.RAISED_HOVER);
		Theme.roundRect(graphics, on ? x + SWITCH_WIDTH - 9 : x + 1, y + 1, 8, 8, 4, on ? Theme.ON_ACCENT : Theme.TEXT);
		handleCursor(graphics);
	}

	private void toggle() {
		change.accept(!value.getAsBoolean());
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		toggle();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (isActive() && event.isSelection()) {
			playDownSound(Minecraft.getInstance().getSoundManager());
			toggle();
			return true;
		}

		return false;
	}

	@Override
	protected MutableComponent createNarrationMessage() {
		return wrapDefaultNarrationMessage(CommonComponents.optionStatus(getMessage(), value.getAsBoolean()));
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}
}
