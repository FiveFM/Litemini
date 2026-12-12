package dev.litemini.tool;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

import dev.litemini.gui.LiteminiScreen;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Placements;

/** Boxes around the selected schematic and around the area being saved, shown while the player is working on them. */
public final class ToolOutlines {
	private static final int ACCENT = 0xFF5CC8FF;
	private static final int LOCKED = 0xFF9AA4B2;
	private static final int OTHER = 0x809AA4B2;
	private static final int CORNER_A = 0xFF6FD08C;
	private static final int CORNER_B = 0xFFFFB02E;

	private final SchematicTool tool;
	private final Placements placements;
	private final Selection selection;

	public ToolOutlines(SchematicTool tool, Placements placements, Selection selection) {
		this.tool = tool;
		this.placements = placements;
		this.selection = selection;
	}

	public void draw(Minecraft minecraft) {
		if (!tool.active(minecraft) && !(minecraft.gui.screen() instanceof LiteminiScreen)) {
			return;
		}

		if (tool.mode() == SchematicTool.Mode.CREATE) {
			drawSelection();
		} else {
			drawPlacements(minecraft);
		}
	}

	private void drawPlacements(Minecraft minecraft) {
		for (Placement placement : placements.all()) {
			if (placement.dimension() != minecraft.level.dimension()) {
				continue;
			}

			AABB box = AABB.of(placement.placed().bounds()).inflate(0.01);

			if (placement != placements.selected()) {
				Gizmos.cuboid(box, GizmoStyle.stroke(OTHER, 1));
				continue;
			}

			int color = placement.locked() ? LOCKED : ACCENT;
			Gizmos.cuboid(box, GizmoStyle.stroke(color, 2));
			Gizmos.cuboid(new AABB(placement.origin()).inflate(0.02), GizmoStyle.stroke(color, 3)).setAlwaysOnTop();

			if (placement.oneLayer()) {
				// Also shows where the layer is when there is nothing in it, or when it is done.
				Gizmos.cuboid(new AABB(box.minX, placement.shownY(), box.minZ, box.maxX, placement.shownY() + 1, box.maxZ), GizmoStyle.stroke(color, 2));
			}
		}
	}

	private void drawSelection() {
		BoundingBox box = selection.box();

		if (box != null) {
			Gizmos.cuboid(AABB.of(box).inflate(0.01), GizmoStyle.strokeAndFill(ACCENT, 2, 0x185CC8FF));
		}

		drawCorner(selection.cornerA(), CORNER_A);
		drawCorner(selection.cornerB(), CORNER_B);
	}

	private static void drawCorner(BlockPos corner, int color) {
		if (corner != null) {
			Gizmos.cuboid(new AABB(corner).inflate(0.02), GizmoStyle.strokeAndFill(color, 3, color & 0x40FFFFFF)).setAlwaysOnTop();
		}
	}
}
