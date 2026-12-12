package dev.litemini.gui;

import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

/** Plain text that follows the state of the mod. Wraps when it gets more than one line of room. */
record UiLabel(Supplier<Component> text, int color, int x, int y, int width, boolean atEnd) implements Renderable {
	static final int LINE = 10;

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		Font font = Minecraft.getInstance().font;
		int lineY = y;

		for (FormattedCharSequence line : font.split(text.get(), width)) {
			graphics.text(font, line, atEnd ? x + width - font.width(line) : x, lineY, color, false);
			lineY += LINE;
		}
	}

	static int height(Component text, int width) {
		return Minecraft.getInstance().font.split(text, width).size() * LINE;
	}
}
