package dev.litemini.build;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import dev.litemini.placement.PlacedSchematic;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Transform;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.schematic.RegionBuilder;
import dev.litemini.schematic.Schematic;

/** Saves builds as schematics, and pastes schematics into worlds the player runs themselves. */
public final class WorldEditor {
	/** Larger boxes would take gigabytes of memory. */
	public static final long MAX_VOLUME = 64_000_000;

	private final TickWork serverWork = new TickWork(30);
	private final TickWork clientWork = new TickWork(5);
	private volatile @Nullable PasteJob running;
	private @Nullable Undo undo;

	private record Undo(ResourceKey<Level> dimension, Schematic before, BlockPos corner, List<UUID> addedEntities) {
	}

	public void serverTick() {
		serverWork.tick();
	}

	public void clientTick() {
		clientWork.tick();
	}

	public void worldClosed() {
		serverWork.cancelAll();
		clientWork.cancelAll();
		running = null;
		undo = null;
	}

	/** Pasting writes straight into the world, so it only works in the player's own worlds, in creative. */
	public static boolean canPaste(Minecraft minecraft) {
		return minecraft.getSingleplayerServer() != null && minecraft.player != null && minecraft.player.isCreative();
	}

	/** From 0 to 1, or a negative number when nothing is being pasted. */
	public float pasteProgress() {
		PasteJob job = running;
		return job == null ? -1 : job.progress();
	}

	public boolean canUndo(Minecraft minecraft) {
		return undo != null && running == null && canPaste(minecraft) && minecraft.level.dimension() == undo.dimension;
	}

	/** Completes on the client thread. */
	public CompletableFuture<Void> paste(Minecraft minecraft, Placement placement, boolean clearSpace) {
		ServerLevel level = serverLevel(minecraft);
		Schematic schematic = placement.schematic();
		PlacedSchematic placed = placement.placed();
		BoundingBox box = insideWorld(level, placed.bounds());
		PasteJob job = new PasteJob(level, schematic, placed, clearSpace);
		CaptureJob before = box != null && volume(box) <= MAX_VOLUME ? new CaptureJob(level, box, CaptureJob.Entities.NONE) : null;
		running = job;
		undo = null;

		CompletableFuture<Void> paste = before == null ? serverWork.add(job) : serverWork.addAfter(before, job);
		return paste
			.thenApplyAsync(done -> before == null ? null : Schematic.of("Before pasting", "", List.of(before.result().build("Main"))), Util.backgroundExecutor())
			.whenCompleteAsync((snapshot, error) -> {
				running = null;

				if (snapshot != null) {
					undo = new Undo(level.dimension(), snapshot, new BlockPos(box.minX(), box.minY(), box.minZ()), job.addedEntities());
				}
			}, minecraft)
			.thenApply(snapshot -> null);
	}

	/** Puts back what was there before the last paste. */
	public CompletableFuture<Void> undo(Minecraft minecraft) {
		Undo last = undo;
		ServerLevel level = serverLevel(minecraft);
		PasteJob job = new PasteJob(level, last.before, new PlacedSchematic(last.before, new Transform(last.corner, Rotation.NONE)), true);
		running = job;
		undo = null;

		serverWork.add(() -> {
			for (UUID id : last.addedEntities) {
				Entity entity = level.getEntity(id);

				if (entity != null) {
					entity.discard();
				}
			}

			return true;
		});
		return serverWork.add(job).whenCompleteAsync((done, error) -> running = null, minecraft);
	}

	/** Copies a box of the world into a file. Completes on the client thread. */
	public CompletableFuture<Void> save(Minecraft minecraft, BoundingBox box, boolean withMobs, String name, Path file) {
		String author = minecraft.player.getGameProfile().name();
		return capture(minecraft, box, withMobs).thenAcceptAsync(blocks -> {
			try {
				LitematicFile.write(Schematic.of(name, author, List.of(blocks.build(name))), file);
			} catch (IOException e) {
				throw new CompletionException(e);
			}
		}, Util.ioPool()).whenCompleteAsync((done, error) -> {
		}, minecraft);
	}

	/**
	 * In the player's own world the server side is copied, which knows what is inside chests. Elsewhere only what the
	 * server sent to the client is available.
	 */
	private CompletableFuture<RegionBuilder> capture(Minecraft minecraft, BoundingBox box, boolean withMobs) {
		boolean ownWorld = minecraft.getSingleplayerServer() != null;
		CaptureJob.Entities entities = !ownWorld ? CaptureJob.Entities.NONE : withMobs ? CaptureJob.Entities.ALL : CaptureJob.Entities.DECORATIONS;
		CaptureJob job = new CaptureJob(ownWorld ? serverLevel(minecraft) : minecraft.level, box, entities);
		return (ownWorld ? serverWork : clientWork).add(job).thenApply(done -> job.result());
	}

	/** Whether the client has received every chunk of the box. */
	public static boolean isLoaded(Minecraft minecraft, BoundingBox box) {
		for (int x = box.minX() >> 4; x <= box.maxX() >> 4; x++) {
			for (int z = box.minZ() >> 4; z <= box.maxZ() >> 4; z++) {
				if (minecraft.level.getChunkSource().getChunkNow(x, z) == null) {
					return false;
				}
			}
		}

		return true;
	}

	public static long volume(BoundingBox box) {
		return (long) box.getXSpan() * box.getYSpan() * box.getZSpan();
	}

	private static @Nullable BoundingBox insideWorld(Level level, BoundingBox box) {
		int minY = Math.max(box.minY(), level.getMinY());
		int maxY = Math.min(box.maxY(), level.getMaxY());
		return minY > maxY ? null : new BoundingBox(box.minX(), minY, box.minZ(), box.maxX(), maxY, box.maxZ());
	}

	private static ServerLevel serverLevel(Minecraft minecraft) {
		IntegratedServer server = minecraft.getSingleplayerServer();
		return server.getLevel(minecraft.level.dimension());
	}
}
