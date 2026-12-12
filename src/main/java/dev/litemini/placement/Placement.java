package dev.litemini.placement;

import java.nio.file.Path;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.schematic.Schematic;

/** One loaded schematic and where the player put it. Only touched on the client thread. */
public final class Placement {
	/** What {@link #shownY} gives while the whole build shows. */
	public static final int ALL_LAYERS = Integer.MIN_VALUE;

	private final Path file;
	private final Schematic schematic;
	private final int number;
	private final ResourceKey<Level> dimension;
	private final Runnable onChange;
	private PlacedSchematic placed;
	private boolean locked;
	private boolean visible = true;
	private boolean oneLayer;
	private int layer = 1;

	/** @param number 1, or higher to tell it apart from others with the same name */
	Placement(Path file, Schematic schematic, int number, ResourceKey<Level> dimension, Transform transform, Runnable onChange) {
		this.file = file;
		this.schematic = schematic;
		this.number = number;
		this.dimension = dimension;
		this.placed = new PlacedSchematic(schematic, transform);
		this.onChange = onChange;
	}

	public Path file() {
		return file;
	}

	public String name() {
		return number > 1 ? schematic.name() + " (" + number + ")" : schematic.name();
	}

	int number() {
		return number;
	}

	public Schematic schematic() {
		return schematic;
	}

	public ResourceKey<Level> dimension() {
		return dimension;
	}

	public PlacedSchematic placed() {
		return placed;
	}

	public Transform transform() {
		return placed.transform();
	}

	public BlockPos origin() {
		return transform().origin();
	}

	public void moveTo(BlockPos origin) {
		apply(transform().movedTo(origin));
	}

	public void bringTo(BlockPos feet, Direction facing) {
		apply(transform().movedInFrontOf(feet, facing, schematic.bounds()));
	}

	public void rotate(Rotation by, boolean inPlace) {
		apply(inPlace ? transform().rotatedInPlace(by, schematic.bounds()) : transform().rotatedAroundOrigin(by));
	}

	/** Every move goes through here, so a locked placement can't be moved by any route. */
	private void apply(Transform transform) {
		if (!locked && !transform.equals(transform())) {
			placed = transform.rotation() == placed.transform().rotation()
				? placed.movedTo(transform.origin())
				: new PlacedSchematic(schematic, transform);
			onChange.run();
		}
	}

	public boolean locked() {
		return locked;
	}

	public void setLocked(boolean locked) {
		if (this.locked != locked) {
			this.locked = locked;
			onChange.run();
		}
	}

	public boolean visible() {
		return visible;
	}

	public void setVisible(boolean visible) {
		if (this.visible != visible) {
			this.visible = visible;
			onChange.run();
		}
	}

	/** Whether only one horizontal layer shows, to build from the ground up. */
	public boolean oneLayer() {
		return oneLayer;
	}

	public void setOneLayer(boolean oneLayer) {
		if (this.oneLayer != oneLayer) {
			this.oneLayer = oneLayer;
			onChange.run();
		}
	}

	/** Counted from 1 at the bottom, so it stays the same part of the build when the schematic moves. */
	public int layer() {
		return layer;
	}

	public int layers() {
		return placed.bounds().getYSpan();
	}

	public void setLayer(int layer) {
		int inside = Math.clamp(layer, 1, layers());

		if (this.layer != inside) {
			this.layer = inside;
			onChange.run();
		}
	}

	/** The height in the world of the one layer that shows, or {@link #ALL_LAYERS}. */
	public int shownY() {
		return oneLayer ? placed.bounds().minY() + layer - 1 : ALL_LAYERS;
	}

	/** Whether the hologram has this spot in view, if there is anything there. */
	public boolean shows(BlockPos pos) {
		return visible && (!oneLayer || pos.getY() == shownY());
	}
}
