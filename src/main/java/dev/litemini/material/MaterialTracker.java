package dev.litemini.material;

import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntMaps;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ItemContainerContents;

import dev.litemini.hologram.Hologram;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Placements;

/** Keeps the material list of the selected schematic fresh. Only does work when something changed. */
public final class MaterialTracker {
	private static final int TICKS_BETWEEN_CHECKS = 10;

	private final Placements placements;
	private final Hologram hologram;
	private @Nullable Placement placement;
	private Reference2IntMap<Item> totals = Reference2IntMaps.emptyMap();
	private boolean hasProgress;
	private long progressStamp;
	private Reference2IntOpenHashMap<Item> carried = new Reference2IntOpenHashMap<>();
	private Reference2IntOpenHashMap<Item> scratchCarried = new Reference2IntOpenHashMap<>();
	private int wait;
	/** Replaced as a whole, so the browser page's thread can read it at any time. */
	private volatile @Nullable MaterialList list;

	public MaterialTracker(Placements placements, Hologram hologram) {
		this.placements = placements;
		this.hologram = hologram;
	}

	public @Nullable MaterialList list() {
		return list;
	}

	public void tick(Minecraft minecraft) {
		Placement selected = placements.selected();

		if (selected == null || minecraft.player == null) {
			placement = null;
			list = null;
			return;
		}

		boolean switched = selected != placement;

		if (!switched && --wait > 0) {
			return;
		}

		wait = TICKS_BETWEEN_CHECKS;

		if (switched) {
			placement = selected;
			totals = MaterialList.totals(selected.schematic());
		}

		Hologram.Progress progress = hologram.progress(selected);
		boolean newHasProgress = progress != null;
		long newProgressStamp = newHasProgress ? progress.stamp() : 0L;
		scratchCarried.clear();
		countCarried(minecraft.player.getInventory(), scratchCarried);
		boolean inventoryChanged = !scratchCarried.equals(carried);

		if (switched || list == null || newHasProgress != hasProgress || newProgressStamp != progressStamp || inventoryChanged) {
			hasProgress = newHasProgress;
			progressStamp = newProgressStamp;

			if (inventoryChanged) {
				Reference2IntOpenHashMap<Item> swap = carried;
				carried = scratchCarried;
				scratchCarried = swap;
			}

			list = progress == null
				? MaterialList.of(selected.name(), totals, item -> 0, carried::getInt, false, 0)
				: MaterialList.of(selected.name(), totals, progress::placed, carried::getInt, progress.complete(), progress.wrong());
		}
	}

	/** Counts the inventory, including what is inside shulker boxes and bundles, without cloning ItemStacks. */
	private static void countCarried(Inventory inventory, Reference2IntOpenHashMap<Item> counts) {
		for (ItemStack stack : inventory) {
			count(counts, stack);
		}
	}

	private static void count(Reference2IntOpenHashMap<Item> counts, ItemStack stack) {
		if (!stack.isEmpty()) {
			counts.addTo(stack.getItem(), stack.getCount());
			ItemContainerContents container = stack.get(DataComponents.CONTAINER);

			if (container != null) {
				for (ItemStackTemplate inner : container.nonEmptyItems()) {
					countTemplate(counts, inner);
				}
			}

			BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);

			if (bundle != null) {
				for (ItemStackTemplate inner : bundle.items()) {
					countTemplate(counts, inner);
				}
			}
		}
	}

	// @since 101
	private static void countTemplate(Reference2IntOpenHashMap<Item> counts, ItemStackTemplate template) {
		counts.addTo(template.item().value(), template.count());
		ItemContainerContents container = template.get(DataComponents.CONTAINER);

		if (container != null) {
			for (ItemStackTemplate inner : container.nonEmptyItems()) {
				countTemplate(counts, inner);
			}
		}

		BundleContents bundle = template.get(DataComponents.BUNDLE_CONTENTS);

		if (bundle != null) {
			for (ItemStackTemplate inner : bundle.items()) {
				countTemplate(counts, inner);
			}
		}
	}
	// @end
}
