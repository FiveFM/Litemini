package dev.litemini.gui;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import dev.litemini.Litemini;
import dev.litemini.tool.SchematicTool;

/** The one menu: a panel at the side, so the build stays in view while working on it. Dragging next to it looks around. */
public final class LiteminiScreen extends Screen {
	public enum Tab {
		PLACE(PlaceView::new),
		CREATE(CreateView::new),
		MATERIALS(MaterialsView::new),
		SETTINGS(SettingsView::new);

		private final Function<LiteminiScreen, View> view;

		Tab(Function<LiteminiScreen, View> view) {
			this.view = view;
		}
	}

	private static final int MARGIN = 6;
	private static final int WIDTH = 220;
	private static final int MAX_HEIGHT = 300;
	private static final int PADDING = 8;
	private static Tab lastTab = Tab.PLACE;

	private final Map<Tab, Deque<View>> views = new EnumMap<>(Tab.class);
	private Tab tab;
	private Object builtShape;
	private boolean lookingAround;
	private int panelHeight;

	public LiteminiScreen() {
		this(lastTab);
	}

	public LiteminiScreen(Tab tab) {
		super(Component.translatable("litemini.title"));
		showTab(tab);
	}

	private void showTab(Tab tab) {
		this.tab = tab;
		lastTab = tab;
		builtShape = null;
		views.computeIfAbsent(tab, missing -> {
			Deque<View> stack = new ArrayDeque<>();
			stack.push(tab.view.apply(this));
			return stack;
		});

		if (tab == Tab.PLACE || tab == Tab.CREATE) {
			Litemini.get().tool().setMode(tab == Tab.CREATE ? SchematicTool.Mode.CREATE : SchematicTool.Mode.PLACE);
		}
	}

	private View view() {
		return views.get(tab).peek();
	}

	void open(View view) {
		views.get(tab).push(view);
		builtShape = null;
	}

	void back() {
		if (views.get(tab).size() > 1) {
			views.get(tab).pop();
			builtShape = null;
		}
	}

	/** Like {@link #back()} for a view that finished something in the background, while another tab may be open. */
	void close(View view) {
		for (Deque<View> stack : views.values()) {
			if (stack.size() > 1 && stack.peek() == view) {
				stack.pop();
				builtShape = null;
			}
		}
	}

	<T extends AbstractWidget> T add(T widget) {
		return addRenderableWidget(widget);
	}

	void addDrawing(Renderable renderable) {
		addRenderableOnly(renderable);
	}

	private int panelX() {
		return width - MARGIN - panelWidth();
	}

	private int panelWidth() {
		return Math.min(WIDTH, width - 2 * MARGIN);
	}

	private boolean overPanel(double x, double y) {
		return x >= panelX() && x < panelX() + panelWidth() && y >= MARGIN && y < MARGIN + panelHeight;
	}

	@Override
	protected void init() {
		View view = view();
		int maxPanelHeight = Math.min(MAX_HEIGHT, height - 2 * MARGIN);
		builtShape = view.shape();
		Column column = new Column(this, panelX() + PADDING, MARGIN + PADDING - 2, panelWidth() - 2 * PADDING, MARGIN + maxPanelHeight - PADDING);
		UiButton[] tabs = new UiButton[Tab.values().length];
		int[] tabWidths = new int[tabs.length];

		for (Tab each : Tab.values()) {
			tabs[each.ordinal()] = new UiButton(Component.translatable("litemini.tab." + each.name().toLowerCase(Locale.ROOT)), () -> showTab(each))
				.look(UiButton.Look.PLAIN)
				.selectedWhen(() -> tab == each);
			tabWidths[each.ordinal()] = font.width(tabs[each.ordinal()].getMessage()) + 12;
		}

		column.row(tabWidths, tabs);
		column.space(4);

		if (view.title() != null) {
			UiButton back = new UiButton(Component.translatable("litemini.back"), this::back);
			int titleX = column.x() + 46;
			int titleY = column.textY();
			Component title = view.title();
			addDrawing((graphics, mouseX, mouseY, delta) -> Theme.text(graphics, title.getString(), titleX, titleY, panelWidth() - 2 * PADDING - 46, Theme.TEXT));
			back.setRectangle(40, column.control(), column.x(), column.y());
			add(back);
			column.space(column.control() + 5);
		}

		view.build(column);
		panelHeight = column.end() + PADDING - MARGIN;
	}

	@Override
	protected void repositionElements() {
		rebuildWidgets();
	}

	/** Nothing gets the keyboard on its own, so the menu key closes the menu again right after opening it. */
	@Override
	protected void setInitialFocus() {
	}

	@Override
	public void tick() {
		view().tick();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		Theme.panel(graphics, panelX(), MARGIN, panelWidth(), panelHeight, 7);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
		if (!Objects.equals(builtShape, view().shape())) {
			rebuildWidgets();
		}

		super.extractRenderState(graphics, mouseX, mouseY, delta);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		lookingAround = !overPanel(event.x(), event.y());
		clearFocus();
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
		if (lookingAround) {
			// The world follows the mouse as if it were grabbed.
			minecraft.player.turn(-dx * 2, -dy * 2);
			return true;
		}

		return super.mouseDragged(event, dx, dy);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (super.keyPressed(event)) {
			return true;
		}

		boolean typing = getFocused() instanceof UiField field && field.canConsumeInput();

		if (!typing && Litemini.get().keys().menu().matches(event)) {
			super.onClose();
			return true;
		}

		return false;
	}

	/** Escape first leaves a view opened from a tab, then the menu. */
	@Override
	public void onClose() {
		if (views.get(tab).size() > 1) {
			back();
		} else {
			super.onClose();
		}
	}

	/** Keeps the world running, so the hologram and pasting go on. */
	@Override
	public boolean isPauseScreen() {
		return false;
	}
}
