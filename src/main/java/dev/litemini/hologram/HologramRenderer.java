package dev.litemini.hologram;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.DynamicGpuDataStorageMapped;
import net.minecraft.client.renderer.MappableRingBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Vec3i;
import net.minecraft.data.AtlasIds;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.litemini.Litemini;
import dev.litemini.placement.Placement;

/** Draws the hologram: solid ghosts front-to-back with early-Z, then cutout ghosts, special blocks, and coloured marks. */
public final class HologramRenderer {
	/** Solid blocks have no alpha cutout discard, so the GPU keeps full early-Z rejection. */
	private static final RenderPipeline GHOSTS_SOLID = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.TERRAIN_SNIPPET)
			.withLocation(Litemini.id("pipeline/ghosts_solid"))
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
			.build()
	);
	private static final RenderPipeline GHOSTS_CUTOUT = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.TERRAIN_SNIPPET)
			.withLocation(Litemini.id("pipeline/ghosts_cutout"))
			.withShaderDefine("ALPHA_CUTOUT", 0.1F)
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
			.build()
	);
	private static final RenderPipeline GHOSTS_SOLID_MULTIDRAW = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.MULTIDRAW_TERRAIN_SNIPPET)
			.withLocation(Litemini.id("pipeline/ghosts_solid_multidraw"))
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
			.build()
	);
	private static final RenderPipeline GHOSTS_CUTOUT_MULTIDRAW = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.MULTIDRAW_TERRAIN_SNIPPET)
			.withLocation(Litemini.id("pipeline/ghosts_cutout_multidraw"))
			.withShaderDefine("ALPHA_CUTOUT", 0.1F)
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, true))
			.build()
	);
	private static final RenderPipeline MARKS = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET).withLocation(Litemini.id("pipeline/marks")).build()
	);

	private static final int SECTION_INFO_STRIDE = DynamicGpuData.CHUNK_SECTION_UBO_SIZE;
	private static final int INDIRECT_COMMAND_STRIDE = RenderPass.INDIRECT_INDEXED_DRAW_SIZE;
	private static final Optional<Vector4fc> CLEAR_TRANSPARENT = Optional.of(new Vector4f(0, 0, 0, 0));
	private static final Vector4fc WHITE = new Vector4f(1, 1, 1, 1);
	private static final Vector3fc NO_OFFSET = new Vector3f();
	private static final Matrix4fc IDENTITY = new Matrix4f();
	private static final List<String> CHUNK_SECTION_UNIFORM = List.of("ChunkSection");
	private static final List<String> DYNAMIC_TRANSFORMS_UNIFORM = List.of("DynamicTransforms");
	private static final Comparator<Visible> FRONT_TO_BACK = Comparator.comparingDouble(visible -> visible.distSqr);

	private final Hologram hologram;
	private final SpecialBlocks specialBlocks = new SpecialBlocks();

	/** Reusable per-frame scratch storage, eliminating per-frame object allocations on the render thread. */
	private final List<Visible> visiblePool = new ArrayList<>();
	private final List<Visible> visible = new ArrayList<>();
	private final IntArrayList ghostCoords = new IntArrayList();
	private final List<IndirectGroup> solidGroups = new ArrayList<>();
	private final List<IndirectGroup> cutoutGroups = new ArrayList<>();
	private final List<IndirectGroup> groupPool = new ArrayList<>();
	private int groupsUsed;
	private final List<DynamicGpuData.ChunkSectionInfo> fallbackPositions = new ArrayList<>();
	private final List<RenderPass.Draw<GpuBufferSlice[]>> solidDraws = new ArrayList<>();
	private final List<RenderPass.Draw<GpuBufferSlice[]>> cutoutDraws = new ArrayList<>();
	private final List<RenderPass.Draw<GpuBufferSlice[]>> markDraws = new ArrayList<>();
	private final List<DynamicGpuData.Transform> markPositions = new ArrayList<>();

	private boolean checkedMultiDraw;
	private boolean multiDrawIndirect;
	private int lastResetCount;

	/**
	 * Own per-section buffers, kept apart from Minecraft's own so neither side causes the other to recreate buffers.
	 * Written directly as raw ints/floats into mapped ring buffers with zero per-section object allocations.
	 */
	private @Nullable DynamicGpuDataStorageMapped<DynamicGpuData.ChunkSectionInfo> sectionPositionsUniform;
	private @Nullable DirectRingBuffer sectionPositionsInstanced;
	private @Nullable DirectRingBuffer indirectCommands;

	/** Only the ghosts, as big as the window. */
	private @Nullable RenderTarget picture;

	public HologramRenderer(Hologram hologram) {
		this.hologram = hologram;
	}

	/** Loading this class registers the pipelines, which has to happen before the game compiles its shaders. */
	public static void registerPipelines() {
	}

	private static final class Visible {
		GhostSection section;
		int shiftX;
		int shiftY;
		int shiftZ;
		boolean moving;
		double distSqr;
	}

	/** Primitives-only indirect draw list per heap buffer: triples of (indexCount, baseVertex, firstInstance). */
	private static final class IndirectGroup {
		@Nullable GpuBuffer buffer;
		final IntArrayList draws = new IntArrayList();
		long commandOffset;
		int drawCount;

		void reset(GpuBuffer buffer) {
			this.buffer = buffer;
			this.draws.clear();
		}

		void add(int indexCount, int baseVertex, int firstInstance) {
			draws.add(indexCount);
			draws.add(baseVertex);
			draws.add(firstInstance);
		}
	}

	/** Resizable triple-buffered mapped GPU buffer written directly without intermediate Java objects. */
	private static final class DirectRingBuffer {
		private final String label;
		private final @GpuBuffer.Usage int usage;
		private final List<MappableRingBuffer> retiring = new ArrayList<>();
		private MappableRingBuffer ring;
		private int capacityBytes;

		private DirectRingBuffer(String label, @GpuBuffer.Usage int usage, int initialBytes) {
			this.label = label;
			this.usage = usage | GpuBuffer.USAGE_MAP_WRITE;
			this.capacityBytes = Mth.smallestEncompassingPowerOfTwo(initialBytes);
			this.ring = new MappableRingBuffer(() -> label, this.usage, this.capacityBytes);
		}

		GpuBufferSlice beginFrame(int requiredBytes) {
			ring.rotate();

			if (!retiring.isEmpty()) {
				for (int i = 0; i < retiring.size(); i++) {
					retiring.get(i).close();
				}

				retiring.clear();
			}

			if (requiredBytes > capacityBytes) {
				capacityBytes = Mth.smallestEncompassingPowerOfTwo(requiredBytes);
				retiring.add(ring);
				ring = new MappableRingBuffer(() -> label, usage, capacityBytes);
			}

			return ring.currentBuffer().slice(0, requiredBytes);
		}
	}

	private boolean canMultiDrawIndirect() {
		if (!checkedMultiDraw) {
			checkedMultiDraw = true;
			DeviceInfo info = RenderSystem.getDevice().getDeviceInfo();
			multiDrawIndirect = info.features().drawIndirect()
				&& info.features().multiDrawIndirect()
				&& info.features().nonZeroFirstInstance()
				&& info.limits().maxDrawIndirectDrawCount() > 0
				&& !info.hintsAndWorkarounds().multiDrawIndirectHasKnownIssues();
		}

		return multiDrawIndirect;
	}

	private void findVisible(Frustum frustum, Vec3 cameraPos) {
		visible.clear();

		if (!hologram.enabled()) {
			return;
		}

		int used = 0;

		for (Map.Entry<Placement, Hologram.Shown> entry : hologram.shown()) {
			if (!entry.getKey().visible()) {
				continue;
			}

			Hologram.Shown view = entry.getValue();
			boolean moving = view.previous != null;
			GhostPlacement ghost = moving ? view.previous : view.current;
			Vec3i shift = moving ? Hologram.shift(view.previous, view.current) : Vec3i.ZERO;
			int sx = shift.getX();
			int sy = shift.getY();
			int sz = shift.getZ();

			for (GhostSection section : ghost.visibleSlice()) {
				if (section.hasMeshes() && ghost.drawable(section)) {
					AABB box = moving ? section.box.move(sx, sy, sz) : section.box;

					if (frustum.isVisible(box)) {
						Visible item;

						if (used < visiblePool.size()) {
							item = visiblePool.get(used);
						} else {
							item = new Visible();
							visiblePool.add(item);
						}

						used++;
						item.section = section;
						item.shiftX = sx;
						item.shiftY = sy;
						item.shiftZ = sz;
						item.moving = moving;
						double dx = section.pos.minBlockX() + sx + 8.0 - cameraPos.x;
						double dy = section.pos.minBlockY() + sy + 8.0 - cameraPos.y;
						double dz = section.pos.minBlockZ() + sz + 8.0 - cameraPos.z;
						item.distSqr = dx * dx + dy * dy + dz * dz;
						visible.add(item);
					}
				}
			}
		}

		if (visible.size() > 1) {
			visible.sort(FRONT_TO_BACK);
		}
	}

	public void render(Minecraft minecraft, CameraRenderState camera) {
		int resets = hologram.resetCount();

		if (resets != lastResetCount) {
			lastResetCount = resets;
			specialBlocks.reset();
		}

		findVisible(camera.cullFrustum, camera.pos);

		if (visible.isEmpty()) {
			return;
		}

		for (int i = 0; i < visible.size(); i++) {
			Visible each = visible.get(i);
			specialBlocks.add(each.section, each.shiftX, each.shiftY, each.shiftZ, camera.pos);
		}

		boolean useMultiDraw = canMultiDrawIndirect();
		ghostCoords.clear();
		solidGroups.clear();
		cutoutGroups.clear();
		groupsUsed = 0;
		fallbackPositions.clear();
		solidDraws.clear();
		cutoutDraws.clear();
		markDraws.clear();
		markPositions.clear();
		int maxIndices = 0;
		int totalIndirectDraws = 0;

		for (int i = 0; i < visible.size(); i++) {
			Visible each = visible.get(i);
			GhostSection section = each.section;
			int x = section.pos.minBlockX() + each.shiftX;
			int y = section.pos.minBlockY() + each.shiftY;
			int z = section.pos.minBlockZ() + each.shiftZ;
			GhostMeshPool.SectionMeshes ghosts = section.ghosts;
			GpuBuffer solidBuffer = ghosts != null ? ghosts.solidBuffer() : null;
			GpuBuffer cutoutBuffer = ghosts != null ? ghosts.cutoutBuffer() : null;

			if (solidBuffer != null || cutoutBuffer != null) {
				int sectionIndex;

				if (useMultiDraw) {
					sectionIndex = ghostCoords.size() / 3;
					ghostCoords.add(x);
					ghostCoords.add(y);
					ghostCoords.add(z);
				} else {
					sectionIndex = fallbackPositions.size();
					fallbackPositions.add(new DynamicGpuData.ChunkSectionInfo(x, y, z, 1));
				}

				if (solidBuffer != null) {
					if (useMultiDraw) {
						groupFor(solidGroups, solidBuffer).add(ghosts.solidIndexCount(), ghosts.solidBaseVertex(), sectionIndex);
						totalIndirectDraws++;
					} else {
						solidDraws.add(draw(solidBuffer, ghosts.solidBaseVertex(), ghosts.solidIndexCount(), "ChunkSection", sectionIndex));
					}

					maxIndices = Math.max(maxIndices, ghosts.solidIndexCount());
				}

				if (cutoutBuffer != null) {
					if (useMultiDraw) {
						groupFor(cutoutGroups, cutoutBuffer).add(ghosts.cutoutIndexCount(), ghosts.cutoutBaseVertex(), sectionIndex);
						totalIndirectDraws++;
					} else {
						cutoutDraws.add(draw(cutoutBuffer, ghosts.cutoutBaseVertex(), ghosts.cutoutIndexCount(), "ChunkSection", sectionIndex));
					}

					maxIndices = Math.max(maxIndices, ghosts.cutoutIndexCount());
				}
			}

			// While moving, the comparison with the world is out of date, so don't show it.
			if (section.marks != null && !each.moving) {
				Matrix4f modelView = new Matrix4f(camera.viewRotationMatrix)
					.translate((float) (x - camera.pos.x), (float) (y - camera.pos.y), (float) (z - camera.pos.z));
				markDraws.add(draw(section.marks.buffer(), 0, section.marks.indexCount(), "DynamicTransforms", markDraws.size()));
				markPositions.add(new DynamicGpuData.Transform(modelView, WHITE, NO_OFFSET, IDENTITY));
				maxIndices = Math.max(maxIndices, section.marks.indexCount());
			}
		}

		// Everything that writes to the GPU has to happen before the pass opens.
		boolean hasGhosts = useMultiDraw ? totalIndirectDraws > 0 : !fallbackPositions.isEmpty();
		boolean hasMarks = !markDraws.isEmpty();
		GpuBuffer indices = null;
		IndexType indexType = null;

		if (hasGhosts || hasMarks) {
			RenderSystem.AutoStorageIndexBuffer quads = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
			indices = quads.getBuffer(Math.max(maxIndices, 6));
			indexType = quads.type();
		}

		GpuTextureView atlas = null;
		GpuBufferSlice terrain = null;
		GpuBufferSlice instancedPositions = null;
		GpuBuffer indirectCommandBuffer = null;
		GpuBufferSlice[] uniformPositions = null;

		if (hasGhosts) {
			atlas = minecraft.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).getTextureView();
			terrain = RenderSystem.getDynamicUniforms().writeTerrainTransform(camera.viewRotationMatrix, atlas.getWidth(0), atlas.getHeight(0));

			if (useMultiDraw) {
				instancedPositions = writePositionsInstanced();
				indirectCommandBuffer = writeIndirectCommands(totalIndirectDraws);
			} else {
				uniformPositions = writePositionsUniform(fallbackPositions);
			}
		}

		GpuBufferSlice[] markUniforms = hasMarks
			? RenderSystem.getDynamicUniforms().writeTransforms(markPositions.toArray(DynamicGpuData.Transform[]::new))
			: null;
		RenderTarget target = minecraft.gameRenderer.mainRenderTarget();

		if (hasGhosts) {
			RenderTarget ghosts = picture(target.width, target.height);

			// With the depth of the world, so each side hides what is behind it.
			try (RenderPass pass = openPass("Litemini ghosts", ghosts.getColorTextureView(), CLEAR_TRANSPARENT, target.getDepthTextureView())) {
				pass.setUniform("Sampler0", atlas, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true));
				pass.setUniform("Sampler2", minecraft.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
				pass.setUniform("TerrainUniform", terrain);

				if (useMultiDraw) {
					int maxDrawCount = RenderSystem.getDevice().getDeviceInfo().limits().maxDrawIndirectDrawCount();
					pass.setVertexBuffer(1, instancedPositions);
					pass.setIndexBuffer(indices, indexType);

					if (!solidGroups.isEmpty()) {
						pass.setPipeline(RenderSystem.getCompiledPipeline(GHOSTS_SOLID_MULTIDRAW));
						drawIndirectGroups(pass, solidGroups, indirectCommandBuffer, maxDrawCount);
					}

					if (!cutoutGroups.isEmpty()) {
						pass.setPipeline(RenderSystem.getCompiledPipeline(GHOSTS_CUTOUT_MULTIDRAW));
						drawIndirectGroups(pass, cutoutGroups, indirectCommandBuffer, maxDrawCount);
					}
				} else {
					if (!solidDraws.isEmpty()) {
						pass.setPipeline(RenderSystem.getCompiledPipeline(GHOSTS_SOLID));
						pass.drawMultipleIndexed(solidDraws, indices, indexType, CHUNK_SECTION_UNIFORM, uniformPositions);
					}

					if (!cutoutDraws.isEmpty()) {
						pass.setPipeline(RenderSystem.getCompiledPipeline(GHOSTS_CUTOUT));
						pass.drawMultipleIndexed(cutoutDraws, indices, indexType, CHUNK_SECTION_UNIFORM, uniformPositions);
					}
				}
			}

			ghosts.blitAndBlendToTexture(target.getColorTextureView(), target.getDepthTextureView());
		}

		// After the ghosts, so a ghost wall hides the chests behind it.
		specialBlocks.draw(minecraft, target);

		if (hasMarks) {
			try (RenderPass pass = openPass("Litemini marks", target)) {
				pass.setPipeline(RenderSystem.getCompiledPipeline(MARKS));
				pass.drawMultipleIndexed(markDraws, indices, indexType, DYNAMIC_TRANSFORMS_UNIFORM, markUniforms);
			}
		}

		// Drop per-frame references so unloaded placements and buffers can be collected right away.
		for (int i = 0; i < visible.size(); i++) {
			visible.get(i).section = null;
		}

		for (int i = 0; i < groupsUsed; i++) {
			groupPool.get(i).buffer = null;
		}

		visible.clear();
		ghostCoords.clear();
		solidGroups.clear();
		cutoutGroups.clear();
		fallbackPositions.clear();
		solidDraws.clear();
		cutoutDraws.clear();
		markDraws.clear();
		markPositions.clear();
	}

	private IndirectGroup groupFor(List<IndirectGroup> groups, GpuBuffer buffer) {
		for (int i = 0; i < groups.size(); i++) {
			IndirectGroup existing = groups.get(i);

			if (existing.buffer == buffer) {
				return existing;
			}
		}

		IndirectGroup group;

		if (groupsUsed < groupPool.size()) {
			group = groupPool.get(groupsUsed);
		} else {
			group = new IndirectGroup();
			groupPool.add(group);
		}

		groupsUsed++;
		group.reset(buffer);
		groups.add(group);
		return group;
	}

	private GpuBufferSlice writePositionsInstanced() {
		int sectionCount = ghostCoords.size() / 3;
		int bytes = sectionCount * SECTION_INFO_STRIDE;

		if (sectionPositionsInstanced == null) {
			sectionPositionsInstanced = new DirectRingBuffer("Litemini sections instanced", GpuBuffer.USAGE_VERTEX, Math.max(bytes, 64 * SECTION_INFO_STRIDE));
		}

		GpuBufferSlice slice = sectionPositionsInstanced.beginFrame(bytes);
		int[] coords = ghostCoords.elements();
		int limit = ghostCoords.size();

		try (GpuBufferSlice.MappedView view = slice.map(false, true)) {
			ByteBuffer buf = view.data();

			for (int i = 0; i < limit; i += 3) {
				buf.putInt(coords[i]).putInt(coords[i + 1]).putInt(coords[i + 2]).putFloat(1.0F);
			}
		}

		return slice;
	}

	private GpuBuffer writeIndirectCommands(int totalDraws) {
		int bytes = totalDraws * INDIRECT_COMMAND_STRIDE;

		if (indirectCommands == null) {
			indirectCommands = new DirectRingBuffer("Litemini indirect draws", GpuBuffer.USAGE_INDIRECT_PARAMETERS, Math.max(bytes, 256 * INDIRECT_COMMAND_STRIDE));
		}

		GpuBufferSlice slice = indirectCommands.beginFrame(bytes);

		try (GpuBufferSlice.MappedView view = slice.map(false, true)) {
			ByteBuffer buf = view.data();
			long offset = writeGroupCommands(solidGroups, buf, 0L);
			writeGroupCommands(cutoutGroups, buf, offset);
		}

		return slice.buffer();
	}

	private static long writeGroupCommands(List<IndirectGroup> groups, ByteBuffer buf, long offset) {
		for (int g = 0; g < groups.size(); g++) {
			IndirectGroup group = groups.get(g);
			int[] raw = group.draws.elements();
			int limit = group.draws.size();
			group.commandOffset = offset;
			group.drawCount = limit / 3;

			for (int i = 0; i < limit; i += 3) {
				buf.putInt(raw[i]).putInt(1).putInt(0).putInt(raw[i + 1]).putInt(raw[i + 2]);
			}

			offset += (long) group.drawCount * INDIRECT_COMMAND_STRIDE;
		}

		return offset;
	}

	private static void drawIndirectGroups(RenderPass pass, List<IndirectGroup> groups, GpuBuffer commandBuffer, int maxDrawCount) {
		for (int i = 0; i < groups.size(); i++) {
			IndirectGroup group = groups.get(i);
			pass.setVertexBuffer(0, group.buffer.slice());
			int remaining = group.drawCount;
			long offset = group.commandOffset;

			while (remaining > 0) {
				int batch = Math.min(remaining, maxDrawCount);
				long length = (long) batch * INDIRECT_COMMAND_STRIDE;
				pass.drawIndexedIndirect(commandBuffer.slice(offset, length), batch);
				remaining -= batch;
				offset += length;
			}
		}
	}

	static RenderPass openPass(String name, RenderTarget target) {
		return openPass(name, target.getColorTextureView(), Optional.empty(), target.getDepthTextureView());
	}

	private static RenderPass openPass(String name, GpuTextureView color, Optional<Vector4fc> clearTo, GpuTextureView depth) {
		RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> name, color, clearTo, depth, OptionalDouble.empty());
		RenderSystem.bindDefaultUniforms(pass);
		return pass;
	}

	private RenderTarget picture(int width, int height) {
		if (picture == null) {
			picture = new TextureTarget("Litemini ghosts", width, height, GpuFormat.RGBA8_UNORM, null);
		} else if (picture.width != width || picture.height != height) {
			picture.resize(width, height);
		}

		return picture;
	}

	private GpuBufferSlice[] writePositionsUniform(List<DynamicGpuData.ChunkSectionInfo> positions) {
		if (sectionPositionsUniform == null) {
			sectionPositionsUniform = new DynamicGpuDataStorageMapped<>("Litemini sections", SECTION_INFO_STRIDE, GpuBuffer.USAGE_UNIFORM, 64);
		}

		sectionPositionsUniform.endFrame();
		return sectionPositionsUniform.writeData(positions.toArray(DynamicGpuData.ChunkSectionInfo[]::new));
	}

	private static RenderPass.Draw<GpuBufferSlice[]> draw(GpuBuffer buffer, int baseVertex, int indexCount, String uniform, int index) {
		return new RenderPass.Draw<>(0, buffer, null, null, 0, indexCount, baseVertex, (slices, uploader) -> uploader.setUniform(uniform, slices[index]));
	}
}
