package dev.litemini.gui;

import java.util.HashMap;
import java.util.Map;

import com.mojang.blaze3d.platform.NativeImage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;

import dev.litemini.Litemini;

/** The look of the menu: its colours, and shapes with smooth rounded corners. */
public final class Theme {
	static final int PANEL = 0xF7171B21;
	static final int PANEL_EDGE = 0xFF2C333E;
	static final int RAISED = 0xFF232932;
	static final int RAISED_HOVER = 0xFF2D3541;
	static final int SUNKEN = 0xFF101318;
	static final int TEXT = 0xFFE8EBF0;
	static final int QUIET = 0xFF939DAC;
	static final int DISABLED = 0xFF5B6472;
	static final int ACCENT = 0xFF5CC8FF;
	static final int ACCENT_HOVER = 0xFF86D7FF;
	static final int ON_ACCENT = 0xFF0B2230;
	static final int GOOD = 0xFF6FD08C;
	static final int WARN = 0xFFFFB02E;
	static final int BAD = 0xFFFF6B6B;

	/** One picture of a circle per size in real pixels, so corners are sharp at every GUI scale. */
	private static final Map<Integer, Identifier> CIRCLES = new HashMap<>();

	private Theme() {
	}

	public static void roundRect(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius, int color) {
		int r = Math.min(radius, Math.min(width, height) / 2);

		if (r <= 0) {
			graphics.fill(x, y, x + width, y + height, color);
			return;
		}

		graphics.fill(x + r, y, x + width - r, y + height, color);
		graphics.fill(x, y + r, x + r, y + height - r, color);
		graphics.fill(x + width - r, y + r, x + width, y + height - r, color);
		// @since 6
		int pixels = r * Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
		Identifier circle = CIRCLES.computeIfAbsent(pixels, Theme::drawCircle);
		corner(graphics, circle, x, y, r, pixels, 0, 0, color);
		corner(graphics, circle, x + width - r, y, r, pixels, pixels, 0, color);
		corner(graphics, circle, x, y + height - r, r, pixels, 0, pixels, color);
		corner(graphics, circle, x + width - r, y + height - r, r, pixels, pixels, pixels, color);
		/* @else
		for (int row = 0; row < r; row++) {
			double dy = r - row - 0.5;
			int inset = r - (int) Math.round(Math.sqrt(r * r - dy * dy));
			graphics.fill(x + inset, y + row, x + r, y + row + 1, color);
			graphics.fill(x + width - r, y + row, x + width - inset, y + row + 1, color);
			graphics.fill(x + inset, y + height - row - 1, x + r, y + height - row, color);
			graphics.fill(x + width - r, y + height - row - 1, x + width - inset, y + height - row, color);
		}
		@end */
	}

	public static void panel(GuiGraphicsExtractor graphics, int x, int y, int width, int height, int radius) {
		roundRect(graphics, x - 1, y - 1, width + 2, height + 2, radius + 1, PANEL_EDGE);
		roundRect(graphics, x, y, width, height, radius, PANEL | 0xFF000000);
	}

	public static void bar(GuiGraphicsExtractor graphics, int x, int y, int width, float share, int color) {
		roundRect(graphics, x, y, width, 3, 1, SUNKEN);
		int filled = Math.round(width * Math.clamp(share, 0, 1));

		if (filled > 0) {
			roundRect(graphics, x, y, filled, 3, 1, color);
		}
	}

	static void text(GuiGraphicsExtractor graphics, Component text, int x, int y, int color) {
		graphics.text(Minecraft.getInstance().font, text, x, y, color, false);
	}

	/** Cuts off text that doesn't fit and ends it with dots. */
	static void text(GuiGraphicsExtractor graphics, String text, int x, int y, int maxWidth, int color) {
		graphics.text(Minecraft.getInstance().font, shorten(text, maxWidth), x, y, color, false);
	}

	static String shorten(String text, int maxWidth) {
		Font font = Minecraft.getInstance().font;
		return font.width(text) <= maxWidth ? text : font.plainSubstrByWidth(text, maxWidth - font.width("…")).stripTrailing() + "…";
	}

	// @since 6
	private static void corner(GuiGraphicsExtractor graphics, Identifier circle, int x, int y, int size, int pixels, int u, int v, int color) {
		graphics.blit(RenderPipelines.GUI_TEXTURED, circle, x, y, u, v, size, size, pixels, pixels, pixels * 2, pixels * 2, color);
	}

	private static Identifier drawCircle(int radius) {
		NativeImage image = new NativeImage(radius * 2, radius * 2, false);

		for (int y = 0; y < radius * 2; y++) {
			for (int x = 0; x < radius * 2; x++) {
				double distance = Math.hypot(x + 0.5 - radius, y + 0.5 - radius);
				image.setPixel(x, y, ARGB.white((float) Math.clamp(radius - distance + 0.5, 0, 1)));
			}
		}

		Identifier id = Litemini.id("circle/" + radius);
		DynamicTexture texture = new DynamicTexture(id::toString, image);
		Minecraft.getInstance().getTextureManager().register(id, texture);
		return id;
	}
	// @end
}
