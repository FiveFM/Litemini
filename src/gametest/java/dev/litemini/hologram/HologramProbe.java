package dev.litemini.hologram;

import dev.litemini.placement.Placement;

/** Lets tests see what is really being drawn. */
public final class HologramProbe {
	private HologramProbe() {
	}

	/** How many block faces of a schematic are on screen, wherever the camera points. */
	public static int faces(Hologram hologram, Placement placement) {
		int indices = 0;

		for (var entry : hologram.shown()) {
			if (entry.getKey() == placement && placement.visible() && hologram.enabled()) {
				GhostPlacement ghost = entry.getValue().current;

				for (GhostSection section : ghost.sections()) {
					if (ghost.drawable(section)) {
						indices += section.ghostIndexCount();
					}
				}
			}
		}

		return indices / 6;
	}

	/** How many schematics the hologram still keeps anything for. */
	public static int kept(Hologram hologram) {
		int count = 0;

		for (var ignored : hologram.shown()) {
			count++;
		}

		return count;
	}

	/** How many sections are waiting for a new mesh. */
	public static int waiting(Hologram hologram, Placement placement) {
		int count = 0;

		for (var entry : hologram.shown()) {
			if (entry.getKey() == placement) {
				for (GhostSection section : entry.getValue().current.sections()) {
					count += section.dirty || section.building ? 1 : 0;
				}
			}
		}

		return count;
	}
}
