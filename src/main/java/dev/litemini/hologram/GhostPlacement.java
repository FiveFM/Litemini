package dev.litemini.hologram;

import java.util.ArrayList;
import java.util.List;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import dev.litemini.placement.PlacedSchematic;
import dev.litemini.placement.Placement;

/** The hologram of one schematic at one spot. Moving the schematic makes a new one. */
final class GhostPlacement {
	private static final GhostSection[] EMPTY = new GhostSection[0];

	final PlacedSchematic placed;
	private final int minSectionY;
	private final GhostSection[] allSections;
	private final GhostSection[][] bySectionY;
	private final Long2ObjectMap<GhostSection> sections;
	private final Long2ObjectMap<List<GhostSection>> columns;
	private final Reference2IntOpenHashMap<Item> placedItems = new Reference2IntOpenHashMap<>();
	private int missing;
	private int wrong;
	private int unseen;
	private int changes;
	private volatile boolean closed;
	private int shownY = Placement.ALL_LAYERS;

	GhostPlacement(PlacedSchematic placed) {
		this.placed = placed;
		BoundingBox bounds = placed.bounds();
		int minX = bounds.minX() >> 4;
		int maxX = bounds.maxX() >> 4;
		int minY = bounds.minY() >> 4;
		int maxY = bounds.maxY() >> 4;
		int minZ = bounds.minZ() >> 4;
		int maxZ = bounds.maxZ() >> 4;
		int spanX = maxX - minX + 1;
		int spanY = maxY - minY + 1;
		int spanZ = maxZ - minZ + 1;
		int total = spanX * spanY * spanZ;
		int perLayer = spanX * spanZ;
		this.minSectionY = minY;
		this.allSections = new GhostSection[total];
		this.bySectionY = new GhostSection[spanY][perLayer];
		this.sections = new Long2ObjectOpenHashMap<>(total);
		this.columns = new Long2ObjectOpenHashMap<>(perLayer);

		int flat = 0;
		int columnIndex = 0;

		for (int x = minX; x <= maxX; x++) {
			for (int z = minZ; z <= maxZ; z++) {
				List<GhostSection> column = new ArrayList<>(spanY);

				for (int y = minY; y <= maxY; y++) {
					GhostSection section = new GhostSection(this, SectionPos.of(x, y, z));
					sections.put(section.pos.asLong(), section);
					allSections[flat++] = section;
					bySectionY[y - minY][columnIndex] = section;
					column.add(section);
				}

				columns.put(ChunkPos.pack(x, z), column);
				columnIndex++;
			}
		}

		unseen = total;
	}

	GhostSection[] sections() {
		return allSections;
	}

	/** Only the sections that can currently be seen: every section for whole build, or the single matching Y slice. */
	GhostSection[] visibleSlice() {
		if (shownY == Placement.ALL_LAYERS) {
			return allSections;
		}

		int slice = SectionPos.blockToSectionCoord(shownY) - minSectionY;
		return slice >= 0 && slice < bySectionY.length ? bySectionY[slice] : EMPTY;
	}

	List<GhostSection> column(int chunkX, int chunkZ) {
		return columns.getOrDefault(ChunkPos.pack(chunkX, chunkZ), List.of());
	}

	@Nullable GhostSection sectionAt(BlockPos pos) {
		return placed.bounds().isInside(pos) ? sections.get(SectionPos.asLong(pos)) : null;
	}

	/**
	 * Leaves only one layer in view. Sections without that layer are skipped while drawing, so just the few that do
	 * have it need another mesh.
	 *
	 * @param y its height in the world, or {@link Placement#ALL_LAYERS}
	 * @return whether that changed anything
	 */
	boolean showOnly(int y) {
		if (y == shownY) {
			return false;
		}

		int oldY = shownY;
		shownY = y;

		if (oldY != Placement.ALL_LAYERS) {
			markSlice(SectionPos.blockToSectionCoord(oldY));
		}

		if (y != Placement.ALL_LAYERS) {
			markSlice(SectionPos.blockToSectionCoord(y));
		}

		return true;
	}

	private void markSlice(int sectionY) {
		int slice = sectionY - minSectionY;

		if (slice >= 0 && slice < bySectionY.length) {
			for (GhostSection section : bySectionY[slice]) {
				section.dirty |= section.builtY != shownIn(section);
			}
		}
	}

	boolean hides(GhostSection section) {
		return shownY != Placement.ALL_LAYERS && SectionPos.blockToSectionCoord(shownY) != section.pos.y();
	}

	/**
	 * Whether the meshes a section has now are right to draw. Right after a layer change they may still show more,
	 * and then nothing is better than the wrong thing.
	 */
	boolean drawable(GhostSection section) {
		return !hides(section) && (shownY == Placement.ALL_LAYERS || section.meshY == shownY);
	}

	/** Sections out of view are kept whole, ready for when they come back. */
	int shownIn(GhostSection section) {
		return hides(section) ? Placement.ALL_LAYERS : shownY;
	}

	/** Takes over a finished build and keeps the totals in step, so nothing ever needs to be counted again from scratch. */
	void accept(GhostSection section, SectionBuild.Result result, GhostMeshPool meshPool, boolean uploadMeshes) {
		if (result.hasCounts) {
			for (Reference2IntMap.Entry<Item> entry : section.placedItems.reference2IntEntrySet()) {
				placedItems.addTo(entry.getKey(), -entry.getIntValue());
			}

			missing += result.missing - section.missing;
			wrong += result.wrong - section.wrong;
			unseen -= section.seen ? 0 : 1;
			section.show(result, meshPool, uploadMeshes);

			for (Reference2IntMap.Entry<Item> entry : section.placedItems.reference2IntEntrySet()) {
				placedItems.addTo(entry.getKey(), entry.getIntValue());
			}

			changes++;
		} else {
			section.show(result, meshPool, uploadMeshes);
		}
	}

	int placedCount(Item item) {
		return placedItems.getInt(item);
	}

	int missing() {
		return missing;
	}

	int wrong() {
		return wrong;
	}

	/** Sections that were never compared with the world, because the player hasn't been near them. */
	int unseen() {
		return unseen;
	}

	int changes() {
		return changes;
	}

	boolean closed() {
		return closed;
	}

	void close() {
		closed = true;

		for (GhostSection section : allSections) {
			section.freeMeshes();
		}
	}
}
