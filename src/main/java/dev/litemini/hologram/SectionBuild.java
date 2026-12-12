package dev.litemini.hologram;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntMaps;
import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.client.renderer.block.FluidStateModelSet;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;

import dev.litemini.material.BlockCost;
import dev.litemini.placement.PlacedSchematic;
import dev.litemini.placement.Placement;
import dev.litemini.placement.StateMatch;

/**
 * Compares one 16x16x16 section of the schematic with the world and turns what is missing into a mesh.
 * Runs on a worker thread, so everything it reads is either immutable or a private copy.
 */
record SectionBuild(
	SectionPos pos,
	PlacedSchematic placed,
	@Nullable PalettedContainer<BlockState> world,
	int shownY,
	boolean countAll,
	int worldVersion,
	ClientLevel level,
	// @since 101
	BlockStateModelSet blockModels,
	FluidStateModelSet fluidModels,
	BlockColors blockColors
	/* @else
	net.minecraft.client.renderer.block.BlockRenderDispatcher dispatcher
	@end */
) {
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();
	private static final int GHOST = ARGB.color(175, 225, 240, 255);
	private static final int INITIAL_BUFFER = 1 << 16;
	private static final int MAX_POOLED_BUFFER_BYTES = 256 * 1024;
	private static final int LAYER_AREA = GhostView.SIDE * GhostView.SIDE;

	/** @param shownY the height of the only layer to draw, or {@link Placement#ALL_LAYERS}. */
	static SectionBuild create(
		Minecraft minecraft,
		ClientLevel level,
		SectionPos pos,
		PlacedSchematic placed,
		@Nullable PalettedContainer<BlockState> world,
		int shownY,
		boolean countAll,
		int worldVersion
	) {
		return new SectionBuild(
			pos,
			placed,
			world,
			shownY,
			countAll,
			worldVersion,
			level,
			// @since 101
			minecraft.getModelManager().getBlockStateModelSet(),
			minecraft.getModelManager().getFluidStateModelSet(),
			minecraft.getBlockColors()
			/* @else
			minecraft.getBlockRenderer()
			@end */
		);
	}

	/** Block that Minecraft draws with a special renderer instead of a model, such as a chest. */
	record Special(BlockPos pos, BlockState state) {
	}

	/** Per-worker reusable arrays and renderers, eliminating per-section heap churn on worker threads. */
	static final class Scratch {
		final BlockState[] expected = new BlockState[GhostView.SIDE * GhostView.SIDE * GhostView.SIDE];
		final BlockState[] singleLayer = new BlockState[GhostView.SIDE * GhostView.SIDE * GhostView.SIDE];
		final byte[] marks = new byte[4096];
		final BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		private int dirtySingleLayer = -1;
		// @since 101
		private @Nullable ModelBlockRenderer blockRenderer;
		private @Nullable BlockColors lastBlockColors;
		private @Nullable FluidRenderer fluidRenderer;
		private @Nullable FluidStateModelSet lastFluidModels;

		// @end
		Scratch() {
			Arrays.fill(singleLayer, AIR);
		}

		/** Clears only the previously used Y-slice in {@link #singleLayer} and returns the offset of {@code sliceY}. */
		int prepareSingleLayer(int sliceY) {
			if (dirtySingleLayer >= 0) {
				int from = dirtySingleLayer * LAYER_AREA;
				Arrays.fill(singleLayer, from, from + LAYER_AREA, AIR);
			}

			dirtySingleLayer = sliceY;
			return sliceY * LAYER_AREA;
		}

		// @since 101
		ModelBlockRenderer blockRenderer(BlockColors blockColors) {
			if (blockRenderer == null || lastBlockColors != blockColors) {
				blockRenderer = new ModelBlockRenderer(false, true, blockColors);
				lastBlockColors = blockColors;
			}

			return blockRenderer;
		}

		FluidRenderer fluidRenderer(FluidStateModelSet fluidModels) {
			if (fluidRenderer == null || lastFluidModels != fluidModels) {
				fluidRenderer = new FluidRenderer(fluidModels);
				lastFluidModels = fluidModels;
			}

			return fluidRenderer;
		}
		// @end
	}

	/** Small pool of native vertex buffers shared across worker threads to avoid malloc/free per section. */
	static final class BufferPool {
		private static final int MAX_POOLED = 32;

		private final Queue<ByteBufferBuilder> pool = new ConcurrentLinkedQueue<>();
		private final AtomicInteger size = new AtomicInteger();

		ByteBufferBuilder acquire() {
			ByteBufferBuilder buffer = pool.poll();

			if (buffer != null) {
				size.decrementAndGet();
				return buffer;
			}

			return new ByteBufferBuilder(INITIAL_BUFFER);
		}

		void release(ByteBufferBuilder buffer, int peakBytes, boolean reusable) {
			if (reusable && peakBytes <= MAX_POOLED_BUFFER_BYTES && size.incrementAndGet() <= MAX_POOLED) {
				buffer.clear();
				pool.add(buffer);
				return;
			}

			if (reusable && peakBytes <= MAX_POOLED_BUFFER_BYTES) {
				size.decrementAndGet();
			}

			buffer.close();
		}

		void clear() {
			for (ByteBufferBuilder buffer; (buffer = pool.poll()) != null; ) {
				size.decrementAndGet();
				buffer.close();
			}
		}
	}

	static final class Result implements AutoCloseable {
		/** The layer the meshes were made for, or {@link Placement#ALL_LAYERS}. */
		final int shownY;
		final boolean hasCounts;
		final int worldVersion;
		final Reference2IntMap<Item> placedItems;
		final List<Special> specials = new ArrayList<>();
		int missing;
		int wrong;
		@Nullable MeshData solidGhosts;
		@Nullable MeshData cutoutGhosts;
		@Nullable MeshData marks;
		private final BufferPool pool;
		private @Nullable ByteBufferBuilder solidBuffer;
		private @Nullable ByteBufferBuilder cutoutBuffer;
		private @Nullable ByteBufferBuilder markOnlyBuffer;
		private int solidPeakBytes;
		private int cutoutPeakBytes;
		private int markOnlyPeakBytes;
		private boolean reusable;

		Result(int shownY, boolean hasCounts, int worldVersion, BufferPool pool) {
			this.shownY = shownY;
			this.hasCounts = hasCounts;
			this.worldVersion = worldVersion;
			this.placedItems = hasCounts ? new Reference2IntOpenHashMap<>() : Reference2IntMaps.emptyMap();
			this.pool = pool;
		}

		ByteBufferBuilder solidBuffer() {
			if (solidBuffer == null) {
				solidBuffer = pool.acquire();
			}

			return solidBuffer;
		}

		ByteBufferBuilder cutoutBuffer() {
			if (cutoutBuffer == null) {
				cutoutBuffer = pool.acquire();
			}

			return cutoutBuffer;
		}

		/** Reuses an already-acquired ghost buffer once ghost building finishes, or acquires one just for marks. */
		ByteBufferBuilder markBuffer() {
			if (solidBuffer != null) {
				return solidBuffer;
			}

			if (cutoutBuffer != null) {
				return cutoutBuffer;
			}

			markOnlyBuffer = pool.acquire();
			return markOnlyBuffer;
		}

		void finishBuffers() {
			solidPeakBytes = solidGhosts == null ? 0 : solidGhosts.vertexBuffer().remaining();
			cutoutPeakBytes = cutoutGhosts == null ? 0 : cutoutGhosts.vertexBuffer().remaining();
			int markBytes = marks == null ? 0 : marks.vertexBuffer().remaining();

			if (markOnlyBuffer != null) {
				markOnlyPeakBytes = markBytes;
			} else if (solidBuffer != null) {
				solidPeakBytes += markBytes;
			} else if (cutoutBuffer != null) {
				cutoutPeakBytes += markBytes;
			}

			reusable = true;
		}

		@Override
		public void close() {
			if (solidGhosts != null) {
				solidGhosts.close();
				solidGhosts = null;
			}

			if (cutoutGhosts != null) {
				cutoutGhosts.close();
				cutoutGhosts = null;
			}

			if (marks != null) {
				marks.close();
				marks = null;
			}

			if (solidBuffer != null) {
				pool.release(solidBuffer, solidPeakBytes, reusable);
				solidBuffer = null;
			}

			if (cutoutBuffer != null) {
				pool.release(cutoutBuffer, cutoutPeakBytes, reusable);
				cutoutBuffer = null;
			}

			if (markOnlyBuffer != null) {
				pool.release(markOnlyBuffer, markOnlyPeakBytes, reusable);
				markOnlyBuffer = null;
			}
		}
	}

	Result run(Scratch scratch, BufferPool pool) {
		Result result = new Result(shownY, countAll, worldVersion, pool);

		try {
			build(result, scratch);
			result.finishBuffers();
			return result;
		} catch (Throwable t) {
			result.close();
			throw t;
		}
	}

	private void build(Result result, Scratch scratch) {
		int minX = pos.minBlockX();
		int minY = pos.minBlockY();
		int minZ = pos.minBlockZ();

		// When counts are already up to date and only one layer is shown, unpack and walk just that one Y slice.
		if (!countAll && shownY != Placement.ALL_LAYERS) {
			int localY = shownY - minY;

			if (localY < 0 || localY >= 16) {
				return;
			}

			int sliceOffset = scratch.prepareSingleLayer(localY + 1);

			if (!placed.fillLayer(minX - 1, shownY, minZ - 1, GhostView.SIDE, scratch.singleLayer, sliceOffset)) {
				return;
			}

			buildRange(result, scratch, scratch.singleLayer, scratch.singleLayer, localY, localY, minX, minY, minZ);
			return;
		}

		if (!placed.fill(minX - 1, minY - 1, minZ - 1, GhostView.SIDE, scratch.expected)) {
			return;
		}

		// Blocks in other layers would hide the faces that touch them, so for the model code those aren't there.
		BlockState[] drawn;

		if (shownY == Placement.ALL_LAYERS) {
			drawn = scratch.expected;
		} else {
			int sliceY = shownY - (minY - 1);
			int offset = scratch.prepareSingleLayer(sliceY);
			System.arraycopy(scratch.expected, offset, scratch.singleLayer, offset, LAYER_AREA);
			drawn = scratch.singleLayer;
		}

		buildRange(result, scratch, scratch.expected, drawn, 0, 15, minX, minY, minZ);
	}

	private void buildRange(
		Result result,
		Scratch scratch,
		BlockState[] expected,
		BlockState[] drawn,
		int fromY,
		int toY,
		int minX,
		int minY,
		int minZ
	) {
		GhostView view = new GhostView(level, drawn, minX - 1, minY - 1, minZ - 1);
		// @since 101
		ModelBlockRenderer blockRenderer = scratch.blockRenderer(blockColors);
		FluidRenderer fluidRenderer = scratch.fluidRenderer(fluidModels);
		LazyMeshes meshes = new LazyMeshes(result);
		int[] quads = new int[1];
		BlockQuadOutput output = (qx, qy, qz, quad, instance) -> {
			quads[0]++;
			Tinted target = quad.materialInfo().layer() == ChunkSectionLayer.SOLID ? meshes.solid() : meshes.cutout();
			target.putBlockBakedQuad(qx, qy, qz, quad, instance);
		};

		/* @else
		var pose = new com.mojang.blaze3d.vertex.PoseStack();
		var random = net.minecraft.util.RandomSource.create();
		LazyMeshes meshes = new LazyMeshes(result);
		@end */
		byte[] marks = scratch.marks;
		BlockPos.MutableBlockPos cursor = scratch.cursor;
		boolean wholeSection = shownY == Placement.ALL_LAYERS;
		int minMarkY = 16;
		int maxMarkY = -1;

		try {
			for (int y = fromY; y <= toY; y++) {
				boolean inView = wholeSection || shownY == minY + y;
				int yIdx = (y + 1) * LAYER_AREA;
				int markY = y << 8;

				for (int z = 0; z < 16; z++) {
					int yzIdx = yIdx + (z + 1) * GhostView.SIDE + 1;
					int markYZ = markY | z << 4;

					for (int x = 0; x < 16; x++) {
						int idx = yzIdx + x;
						BlockState wanted = expected[idx];

						if (wanted.isAir()) {
							continue;
						}

						BlockState actual = world == null ? AIR : world.get(x, y, z);
						StateMatch match = StateMatch.of(wanted, actual);

						if (countAll) {
							countPlaced(result.placedItems, wanted, actual, match);
						}

						switch (match) {
							case MATCH -> {
							}
							case WRONG_BLOCK, WRONG_STATE -> {
								if (countAll) {
									result.wrong++;
								}

								if (inView) {
									marks[markYZ | x] = (byte) (match == StateMatch.WRONG_BLOCK ? MarkMesh.WRONG_BLOCK : MarkMesh.WRONG_STATE);
									if (y < minMarkY) {
										minMarkY = y;
									}

									if (y > maxMarkY) {
										maxMarkY = y;
									}
								}
							}
							case MISSING -> {
								if (countAll) {
									result.missing++;
								}

								if (!inView) {
									continue;
								}

								// @since 2
								// A solid cube surrounded by six solid cubes has every face culled and emits no quads.
								if (wholeSection
									&& !wanted.hasBlockEntity()
									&& wanted.isSolidRender()
									&& wanted.getFluidState().isEmpty()
									&& drawn[idx - 1].isSolidRender()
									&& drawn[idx + 1].isSolidRender()
									&& drawn[idx - GhostView.SIDE].isSolidRender()
									&& drawn[idx + GhostView.SIDE].isSolidRender()
									&& drawn[idx - LAYER_AREA].isSolidRender()
									&& drawn[idx + LAYER_AREA].isSolidRender()) {
									continue;
								}

								// @end
								cursor.set(minX + x, minY + y, minZ + z);
								FluidState fluid = wanted.getFluidState();

								if (!fluid.isEmpty()) {
									// @since 101
									fluidRenderer.tesselate(view, cursor, layer -> meshes.cutout(), wanted, fluid);
									/* @else
									dispatcher.renderLiquid(cursor, view, meshes.cutout(), wanted, fluid);
									@end */
								}

								if (wanted.getRenderShape() == RenderShape.MODEL) {
									// @since 101
									quads[0] = 0;
									blockRenderer.tesselateBlock(output, x, y, z, view, cursor, wanted, blockModels.get(wanted), wanted.getSeed(cursor));

									if (quads[0] == 0 && wanted.hasBlockEntity()) {
									/* @else
									pose.pushPose();
									pose.translate(x, y, z);
									random.setSeed(wanted.getSeed(cursor));
									dispatcher.renderBatched(wanted, cursor, view, pose, meshes.solid(), true, dispatcher.getBlockModel(wanted).collectParts(random));
									pose.popPose();
								} else {
									if (wanted.hasBlockEntity()) {
									@end */
										result.specials.add(new Special(cursor.immutable(), wanted));
										marks[markYZ | x] = MarkMesh.GHOST;
										if (y < minMarkY) {
											minMarkY = y;
										}

										if (y > maxMarkY) {
											maxMarkY = y;
										}
									}
								}
							}
						}
					}
				}
			}

			result.solidGhosts = meshes.buildSolid();
			result.cutoutGhosts = meshes.buildCutout();

			if (minMarkY <= maxMarkY) {
				BufferBuilder markBuilder = new BufferBuilder(result.markBuffer(), PrimitiveTopology.QUADS, DefaultVertexFormat.POSITION_COLOR);
				result.marks = MarkMesh.build(marks, minMarkY, maxMarkY, markBuilder);
			}
		} finally {
			if (minMarkY <= maxMarkY) {
				Arrays.fill(marks, minMarkY << 8, (maxMarkY + 1) << 8, (byte) 0);
			}
		}
	}

	private void countPlaced(Reference2IntMap<Item> placedItems, BlockState wanted, BlockState actual, StateMatch match) {
		boolean rightBlock = match == StateMatch.MATCH || match == StateMatch.WRONG_STATE;

		if (rightBlock) {
			for (BlockCost cost : placed.cost(wanted)) {
				// A half-finished stack, like one candle out of three, counts for what is already there.
				int count = match == StateMatch.MATCH ? cost.count() : Math.min(cost.count(), StateMatch.count(actual));
				placedItems.mergeInt(cost.item(), count, Integer::sum);
			}
		}
	}

	/** Lazily begins solid and cutout vertex buffers only when a section emits quads for them. */
	private static final class LazyMeshes {
		private final Result result;
		private @Nullable BufferBuilder solidBuilder;
		private @Nullable Tinted solidTinted;
		private @Nullable BufferBuilder cutoutBuilder;
		private @Nullable Tinted cutoutTinted;

		private LazyMeshes(Result result) {
			this.result = result;
		}

		Tinted solid() {
			if (solidTinted == null) {
				solidBuilder = new BufferBuilder(result.solidBuffer(), PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK);
				solidTinted = new Tinted(solidBuilder);
			}

			return solidTinted;
		}

		Tinted cutout() {
			if (cutoutTinted == null) {
				cutoutBuilder = new BufferBuilder(result.cutoutBuffer(), PrimitiveTopology.QUADS, DefaultVertexFormat.BLOCK);
				cutoutTinted = new Tinted(cutoutBuilder);
			}

			return cutoutTinted;
		}

		@Nullable MeshData buildSolid() {
			return solidBuilder == null ? null : solidBuilder.build();
		}

		@Nullable MeshData buildCutout() {
			return cutoutBuilder == null ? null : cutoutBuilder.build();
		}
	}

	/** Turns solid model colours into see-through, slightly blue ghost colours. */
	private record Tinted(BufferBuilder target) implements VertexConsumer {
		@Override
		public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light, float nx, float ny, float nz) {
			target.addVertex(x, y, z, ARGB.multiply(color, GHOST), u, v, overlay, light, nx, ny, nz);
		}

		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			target.addVertex(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			return setColor(ARGB.color(a, r, g, b));
		}

		@Override
		public VertexConsumer setColor(int color) {
			target.setColor(ARGB.multiply(color, GHOST));
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			target.setUv(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			target.setUv1(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			target.setUv2(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv3(float u, float v) {
			target.setUv3(u, v);
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			target.setNormal(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float width) {
			target.setLineWidth(width);
			return this;
		}
	}
}
