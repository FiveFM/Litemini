package dev.litemini.hologram;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import it.unimi.dsi.fastutil.objects.ReferenceLinkedOpenHashSet;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;

import dev.litemini.Config;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Placements;

/**
 * Keeps the holograms up to date with the world, a little per frame. Sections near the player come first and blocks
 * that just changed come before everything else.
 */
public final class Hologram {
	/** How long a frame may spend on handing meshes to the graphics card: a tenth of it, within these limits. */
	private static final long MIN_UPLOAD_NANOS = 1_500_000;
	private static final long MAX_UPLOAD_NANOS = 4_000_000;
	/** Caps how long dispatching background section builds may take on a single frame (e.g. while dragging). */
	private static final long MAX_DISPATCH_NANOS = 1_200_000;
	private static final int MIN_DISPATCH_PER_FRAME = 32;

	private final Config config;
	private final Placements placements;
	private final SectionWorkers workers = new SectionWorkers();
	private final GhostMeshPool meshPool = new GhostMeshPool();
	private final Map<Placement, Shown> shown = new IdentityHashMap<>();
	private final ReferenceLinkedOpenHashSet<GhostSection> changed = new ReferenceLinkedOpenHashSet<>();
	/** Farthest first, and those out of view before that, so the next one to build is taken off the end. */
	private final List<GhostSection> waiting = new ArrayList<>();
	private boolean waitingStale = true;
	private @Nullable SectionPos lastCamera;
	private @Nullable ClientLevel level;
	private long lastFrame;
	private int resetCount;

	public Hologram(Config config, Placements placements) {
		this.config = config;
		this.placements = placements;
	}

	/** What is on screen for a placement: the current build and, until that is ready, the one from before the last move. */
	static final class Shown {
		GhostPlacement current;
		@Nullable GhostPlacement previous;

		Shown(GhostPlacement current) {
			this.current = current;
		}

		void close() {
			current.close();

			if (previous != null) {
				previous.close();
			}
		}
	}

	public boolean enabled() {
		return config.holograms();
	}

	public void setEnabled(boolean enabled) {
		config.setHolograms(enabled);
	}

	int resetCount() {
		return resetCount;
	}

	Iterable<Map.Entry<Placement, Shown>> shown() {
		return shown.entrySet();
	}

	/** Called once per frame, before anything is drawn. */
	public void update(Minecraft minecraft) {
		if (minecraft.level != level) {
			reset();
			level = minecraft.level;
		}

		if (level == null) {
			return;
		}

		followPlacements();
		takeFinished();
		startBuilds(minecraft);
	}

	private void followPlacements() {
		boolean closedAny = false;
		var iterator = shown.entrySet().iterator();

		while (iterator.hasNext()) {
			Map.Entry<Placement, Shown> entry = iterator.next();

			if (!placements.all().contains(entry.getKey())) {
				entry.getValue().close();
				iterator.remove();
				closedAny = true;
			}
		}

		for (Placement placement : placements.all()) {
			if (placement.dimension() != level.dimension()) {
				continue;
			}

			Shown view = shown.get(placement);

			if (view == null) {
				view = new Shown(new GhostPlacement(placement.placed()));
				shown.put(placement, view);
				waitingStale = true;
			} else if (view.current.placed != placement.placed()) {
				closedAny |= replace(view, placement);
				waitingStale = true;
			}

			waitingStale |= view.current.showOnly(placement.shownY());

			if (view.previous != null) {
				// Nothing is built for it any more, so a section that showed another layer is simply left out.
				view.previous.showOnly(placement.shownY());
			}
		}

		if (closedAny) {
			workers.pruneClosed();
		}
	}

	private boolean replace(Shown view, Placement placement) {
		boolean closedAny = false;

		// Mid-move the half-built one is dropped and the last complete one stays, drawn shifted to the new spot.
		if (view.previous == null) {
			view.previous = view.current;
		} else {
			view.current.close();
			closedAny = true;
		}

		if (view.previous.placed.transform().rotation() != placement.transform().rotation()) {
			view.previous.close();
			view.previous = null;
			closedAny = true;
		}

		view.current = new GhostPlacement(placement.placed());
		return closedAny;
	}

	private void takeFinished() {
		long now = System.nanoTime();
		long deadline = now + Math.clamp((now - lastFrame) / 10, MIN_UPLOAD_NANOS, MAX_UPLOAD_NANOS);
		lastFrame = now;
		SectionWorkers.Finished next;

		while ((next = workers.poll()) != null) {
			GhostSection section = next.section();
			section.building = false;
			boolean closed = section.owner.closed();

			try (SectionBuild.Result result = next.result()) {
				// A null result means the build failed or was cancelled. Failures are logged and retried on change.
				if (result != null && !closed) {
					section.owner.accept(section, result, meshPool, loaded(section));
				} else if (result == null && !closed) {
					// The meshes from before are still there, so a later layer change has to know which layer they show.
					section.builtY = section.meshY;
				}
			}

			if (section.dirty && !closed) {
				changed.add(section);
			}

			if (!closed && System.nanoTime() >= deadline) {
				break;
			}
		}
	}

	private void startBuilds(Minecraft minecraft) {
		SectionPos camera = SectionPos.of(minecraft.gameRenderer.mainCamera().position());

		if (waitingStale || !camera.equals(lastCamera)) {
			lastCamera = camera;
			waitingStale = false;
			findWaiting(camera);
		}

		while (!changed.isEmpty()) {
			start(minecraft, changed.removeFirst(), true);
		}

		long dispatchDeadline = System.nanoTime() + MAX_DISPATCH_NANOS;
		int dispatched = 0;

		while (workers.hasRoom() && !waiting.isEmpty()) {
			start(minecraft, waiting.removeLast(), false);

			if (++dispatched >= MIN_DISPATCH_PER_FRAME && System.nanoTime() >= dispatchDeadline) {
				break;
			}
		}

		for (Shown view : shown.values()) {
			if (view.previous != null && caughtUp(view.current)) {
				view.previous.close();
				view.previous = null;
			}
		}
	}

	/**
	 * Whether a moved hologram is built everywhere it can be seen, so the one from before the move can go. Parts that
	 * are out of view, or where the world isn't loaded, don't have to wait, and neither do other schematics.
	 */
	private boolean caughtUp(GhostPlacement ghost) {
		for (GhostSection section : ghost.visibleSlice()) {
			if ((section.dirty || section.building) && loaded(section)) {
				return false;
			}
		}

		return true;
	}

	/** Whether parts near the player are still being built. */
	public boolean busy() {
		return waitingStale || !waiting.isEmpty() || !changed.isEmpty() || !workers.idle();
	}

	private void findWaiting(SectionPos camera) {
		waiting.clear();

		for (Shown view : shown.values()) {
			for (GhostSection section : view.current.sections()) {
				if (section.dirty && !section.building && loaded(section)) {
					waiting.add(section);
				}
			}
		}

		if (waiting.size() > 1) {
			int cx = camera.x();
			int cy = camera.y();
			int cz = camera.z();
			waiting.sort((a, b) -> {
				int hidden = Boolean.compare(b.owner.hides(b), a.owner.hides(a));

				if (hidden != 0) {
					return hidden;
				}

				long da = distSqr(a.pos, cx, cy, cz);
				long db = distSqr(b.pos, cx, cy, cz);
				return Long.compare(db, da);
			});
		}
	}

	private static long distSqr(SectionPos pos, int cx, int cy, int cz) {
		long dx = pos.x() - cx;
		long dy = pos.y() - cy;
		long dz = pos.z() - cz;
		return dx * dx + dy * dy + dz * dz;
	}

	private void start(Minecraft minecraft, GhostSection section, boolean urgent) {
		if (!section.dirty || section.building || section.owner.closed()) {
			return;
		}

		LevelChunk chunk = level.getChunkSource().getChunkNow(section.pos.x(), section.pos.z());

		if (chunk == null) {
			return;
		}

		int index = level.getSectionIndexFromSectionY(section.pos.y());
		boolean insideWorld = index >= 0 && index < chunk.getSectionsCount();
		PalettedContainer<BlockState> world = insideWorld && !chunk.getSection(index).hasOnlyAir() ? chunk.getSection(index).getStates().copy() : null;
		section.dirty = false;
		section.building = true;
		section.builtY = section.owner.shownIn(section);
		int targetWorldVersion = section.worldVersion;
		boolean countAll = section.countedVersion != targetWorldVersion;
		workers.start(
			section,
			SectionBuild.create(minecraft, level, section.pos, section.owner.placed, world, section.builtY, countAll, targetWorldVersion),
			urgent
		);
	}

	private boolean loaded(GhostSection section) {
		return level != null && level.getChunkSource().getChunkNow(section.pos.x(), section.pos.z()) != null;
	}

	public void blockChanged(ClientLevel where, BlockPos pos) {
		if (where == level) {
			for (Shown view : shown.values()) {
				GhostSection section = view.current.sectionAt(pos);

				if (section != null) {
					section.dirty = true;
					section.worldVersion++;

					if (!section.building) {
						changed.add(section);
					}
				}
			}
		}
	}

	public void chunkLoaded(ClientLevel where, LevelChunk chunk) {
		if (where == level) {
			for (Shown view : shown.values()) {
				for (GhostSection section : view.current.column(chunk.getPos().x(), chunk.getPos().z())) {
					section.dirty = true;
					section.worldVersion++;
					waitingStale = true;
				}
			}
		}
	}

	public void chunkUnloaded(ClientLevel where, LevelChunk chunk) {
		if (where == level) {
			for (Shown view : shown.values()) {
				view.current.column(chunk.getPos().x(), chunk.getPos().z()).forEach(GhostSection::freeMeshes);

				if (view.previous != null) {
					view.previous.column(chunk.getPos().x(), chunk.getPos().z()).forEach(GhostSection::freeMeshes);
				}
			}
		}
	}

	/** Throws everything away and starts over, for example after switching resource packs or leaving the world. */
	public void reset() {
		resetCount++;
		shown.values().forEach(Shown::close);
		shown.clear();
		changed.clear();
		waiting.clear();
		waitingStale = true;
		level = null;
		lastCamera = null;
		workers.pruneClosed();

		// Builds that are done but not taken yet would wait for the next world otherwise.
		for (SectionWorkers.Finished next; (next = workers.poll()) != null; ) {
			next.section().building = false;

			if (next.result() != null) {
				next.result().close();
			}
		}

		meshPool.close();
		workers.clearBuffers();
	}

	/** How far along a placement is, or null while it isn't in this dimension. */
	public @Nullable Progress progress(Placement placement) {
		Shown view = shown.get(placement);
		return view == null ? null : new Progress(view.previous != null ? view.previous : view.current);
	}

	/** Reads through to the live counts; use it right away, on the client thread. */
	public static final class Progress {
		private final GhostPlacement ghost;

		private Progress(GhostPlacement ghost) {
			this.ghost = ghost;
		}

		public int placed(Item item) {
			return ghost.placedCount(item);
		}

		public int missing() {
			return ghost.missing();
		}

		public int wrong() {
			return ghost.wrong();
		}

		public boolean complete() {
			return ghost.unseen() == 0;
		}

		/** Zero-allocation identity + change count for tracking updates. */
		public long stamp() {
			return ((long) System.identityHashCode(ghost) << 32) | (ghost.changes() & 0xFFFFFFFFL);
		}
	}

	static Vec3i shift(GhostPlacement from, GhostPlacement to) {
		return to.placed.transform().origin().subtract(from.placed.transform().origin());
	}
}
