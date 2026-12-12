package dev.litemini.material;

import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.schematic.Region;
import dev.litemini.schematic.Schematic;

/**
 * What a build takes and how far along it is, at one moment in time.
 *
 * @param complete false while parts of the build are too far away to compare with the world
 */
public record MaterialList(String name, List<Row> rows, boolean complete, int wrong) {
	/** @param have how many the player carries */
	public record Row(Item item, String name, int total, int placed, int have) {
		public int missing() {
			return Math.max(0, total - placed);
		}

		public int toGather() {
			return Math.max(0, missing() - have);
		}
	}

	/** Everything the schematic is made of, regardless of what is built already. */
	public static Reference2IntMap<Item> totals(Schematic schematic) {
		Reference2IntMap<Item> totals = new Reference2IntOpenHashMap<>();

		for (Region region : schematic.regions()) {
			int[] histogram = region.histogram();

			for (int i = 0; i < histogram.length; i++) {
				BlockState state = region.palette().get(i);

				if (histogram[i] > 0) {
					for (BlockCost cost : BlockCost.of(state)) {
						totals.mergeInt(cost.item(), cost.count() * histogram[i], Integer::sum);
					}
				}
			}
		}

		return totals;
	}

	public static MaterialList of(String name, Reference2IntMap<Item> totals, ToIntFunction<Item> placed, ToIntFunction<Item> have, boolean complete, int wrong) {
		List<Row> rows = totals.reference2IntEntrySet()
			.stream()
			.map(entry -> {
				Item item = entry.getKey();
				return new Row(item, new ItemStack(item).getHoverName().getString(), entry.getIntValue(), placed.applyAsInt(item), have.applyAsInt(item));
			})
			.sorted(Comparator.comparingInt(Row::toGather).thenComparingInt(Row::missing).reversed().thenComparing(Row::name))
			.toList();
		return new MaterialList(name, rows, complete, wrong);
	}

	public int total() {
		int sum = 0;

		for (Row row : rows) {
			sum += row.total;
		}

		return sum;
	}

	public int placed() {
		int sum = 0;

		for (Row row : rows) {
			sum += Math.min(row.placed, row.total);
		}

		return sum;
	}
}
