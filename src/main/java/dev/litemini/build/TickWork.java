package dev.litemini.build;

import java.util.Queue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;

/** Runs long jobs on a game thread, a slice per tick, so the game keeps running smoothly meanwhile. */
public final class TickWork {
	public interface Job {
		/** Does one small piece of work. Returns true when everything is done. */
		boolean advance();
	}

	private record Running(Job job, CompletableFuture<Void> done) {
	}

	private final long budgetNanos;
	private final Queue<Running> queue = new ConcurrentLinkedQueue<>();

	public TickWork(long budgetMillis) {
		this.budgetNanos = budgetMillis * 1_000_000;
	}

	/** Can be called from any thread. The future completes on the thread that calls {@link #tick}. */
	public CompletableFuture<Void> add(Job job) {
		CompletableFuture<Void> done = new CompletableFuture<>();
		queue.add(new Running(job, done));
		return done;
	}

	/** A failed or cancelled capture must never start the edit that depends on it. */
	public CompletableFuture<Void> addAfter(Job capture, Job edit) {
		return add(capture).thenCompose(done -> add(edit));
	}

	public void tick() {
		long deadline = System.nanoTime() + budgetNanos;
		Running current;

		while ((current = queue.peek()) != null && System.nanoTime() < deadline) {
			try {
				if (current.job.advance()) {
					queue.remove(current);
					current.done.complete(null);
				}
			} catch (RuntimeException e) {
				queue.remove(current);
				current.done.completeExceptionally(e);
			}
		}
	}

	/** Drops everything, for when the world closes. */
	public void cancelAll() {
		Running next;

		while ((next = queue.poll()) != null) {
			next.done.cancel(false);
		}
	}
}
