package dev.litemini.gui;

import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** A flat button. Its label and whether it can be pressed follow the state of the mod by themselves. */
final class UiButton extends AbstractWidget {
	enum Look {
		/** The one thing most people open the view for. */
		PRIMARY,
		NORMAL,
		/** No background until hovered. */
		PLAIN
	}

	private final Supplier<Component> label;
	private final Runnable action;
	private Look look = Look.NORMAL;
	private BooleanSupplier enabled = () -> true;
	private BooleanSupplier selected = () -> false;

	UiButton(Component label, Runnable action) {
		this(() -> label, action);
	}

	UiButton(Supplier<Component> label, Runnable action) {
		super(0, 0, 0, 0, label.get());
		this.label = label;
		this.action = action;
	}

	UiButton look(Look look) {
		this.look = look;
		return this;
	}

	UiButton enabledWhen(BooleanSupplier enabled) {
		this.enabled = enabled;
		this.active = enabled.getAsBoolean();
		return this;
	}

	/** Drawn as switched on, for tabs and either-or choices. */
	UiButton selectedWhen(BooleanSupplier selected) {
		this.selected = selected;
		return this;
	}

	UiButton tooltip(Component text) {
		setTooltip(Tooltip.create(text));
		return this;
	}

	@Override
	protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		active = enabled.getAsBoolean();
		setMessage(label.get());
		boolean on = selected.getAsBoolean();
		boolean lit = active && isHoveredOrFocused();
		int background = switch (look) {
			case PRIMARY -> !active ? Theme.RAISED : lit ? Theme.ACCENT_HOVER : Theme.ACCENT;
			case NORMAL -> on || lit ? Theme.RAISED_HOVER : Theme.RAISED;
			case PLAIN -> on ? Theme.RAISED_HOVER : lit ? Theme.RAISED : 0;
		};
		int color = !active ? Theme.DISABLED : look == Look.PRIMARY ? Theme.ON_ACCENT : on ? Theme.ACCENT : look == Look.PLAIN && !lit ? Theme.QUIET : Theme.TEXT;

		if (background != 0) {
			Theme.roundRect(graphics, getX(), getY(), width, height, 4, background);
		}

		String text = Theme.shorten(getMessage().getString(), width - 6);
		int textWidth = Minecraft.getInstance().font.width(text);
		Theme.text(graphics, text, getX() + (width - textWidth + 1) / 2, getY() + (height - 8) / 2, width, color);
		handleCursor(graphics);
	}

	@Override
	public void onClick(MouseButtonEvent event, boolean doubleClick) {
		action.run();
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (isActive() && event.isSelection()) {
			playDownSound(Minecraft.getInstance().getSoundManager());
			action.run();
			return true;
		}

		return false;
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		defaultButtonNarrationText(output);
	}

	/** For screen readers, which can't see that a button is lit up. */
	@Override
	protected net.minecraft.network.chat.MutableComponent createNarrationMessage() {
		Component name = selected.getAsBoolean() ? CommonComponents.optionStatus(getMessage(), true) : getMessage();
		return wrapDefaultNarrationMessage(name);
	}
}
