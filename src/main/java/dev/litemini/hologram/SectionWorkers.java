package dev.litemini.hologram;

import java.util.Queue;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.LinkedBlockingDeque;

import org.jspecify.annotations.Nullable;

import dev.litemini.Litemini;

/** A few low-priority threads that build section meshes, kept apart from Minecraft's own so they never slow down chunk loading. */
final class SectionWorkers {
	private static final int THREADS = Math.clamp(Runtime.getRuntime().availableProcessors() / 3, 1, 4);
	/** Enough to keep the workers busy across a whole frame without starving between ticks. */
	private static final int MAX_IN_FLIGHT = Math.max(256, THREADS * 128);

	record Finished(GhostSection section, SectionBuild.@Nullable Result result) {
	}

	/** Identity-compared so {@link BlockingDeque#remove} only unlinks the exact queued task. */
	private static final class Task {
		final GhostSection section;
		final SectionBuild build;

		private Task(GhostSection section, SectionBuild build) {
			this.section = section;
			this.build = build;
		}
	}

	private final BlockingDeque<Task> tasks = new LinkedBlockingDeque<>();
	private final Queue<Finished> finished = new ConcurrentLinkedQueue<>();
	private final SectionBuild.BufferPool buffers = new SectionBuild.BufferPool();
	private int inFlight;

	SectionWorkers() {
		for (int i = 1; i <= THREADS; i++) {
			Thread.ofPlatform().name("Litemini hologram " + i).daemon().priority(Thread.MIN_PRIORITY + 1).start(this::work);
		}
	}

	boolean hasRoom() {
		return inFlight < MAX_IN_FLIGHT;
	}

	boolean idle() {
		return inFlight == 0;
	}

	/** An urgent section, where the player just changed something, goes ahead of everything that is still waiting. */
	void start(GhostSection section, SectionBuild build, boolean urgent) {
		inFlight++;
		Task task = new Task(section, build);

		if (urgent) {
			tasks.addFirst(task);
		} else {
			tasks.addLast(task);
		}
	}

	/** Drops queued work belonging to closed placements so moving a schematic doesn't stay clogged behind dead tasks. */
	void pruneClosed() {
		for (Task task : tasks) {
			if (task.section.owner.closed() && tasks.remove(task)) {
				task.section.building = false;
				inFlight--;
			}
		}
	}

	/** Frees pooled native vertex buffers when leaving a world or reloading resource packs. */
	void clearBuffers() {
		buffers.clear();
	}

	private void work() {
		SectionBuild.Scratch scratch = new SectionBuild.Scratch();

		while (true) {
			Task task;

			try {
				task = tasks.take();
			} catch (InterruptedException e) {
				return;
			}

			SectionBuild.Result result = null;

			try {
				if (!task.section.owner.closed()) {
					result = task.build.run(scratch, buffers);
				}
			} catch (Exception e) {
				Litemini.LOGGER.error("Could not build the hologram at {}", task.build.pos(), e);
			} finally {
				finished.add(new Finished(task.section, result));
			}
		}
	}

	@Nullable Finished poll() {
		Finished next = finished.poll();

		if (next != null) {
			inFlight--;
		}

		return next;
	}
}
