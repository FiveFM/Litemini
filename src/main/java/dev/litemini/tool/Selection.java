package dev.litemini.tool;

import org.jspecify.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** The box the player is about to save as a schematic, given by two opposite corners. */
public final class Selection {
	private @Nullable BlockPos cornerA;
	private @Nullable BlockPos cornerB;

	public @Nullable BlockPos cornerA() {
		return cornerA;
	}

	public @Nullable BlockPos cornerB() {
		return cornerB;
	}

	public void setCornerA(@Nullable BlockPos pos) {
		cornerA = pos == null ? null : pos.immutable();
	}

	public void setCornerB(@Nullable BlockPos pos) {
		cornerB = pos == null ? null : pos.immutable();
	}

	public void clear() {
		cornerA = null;
		cornerB = null;
	}

	/** Null until both corners are set. */
	public @Nullable BoundingBox box() {
		return cornerA == null || cornerB == null ? null : BoundingBox.fromCorners(cornerA, cornerB);
	}
}
