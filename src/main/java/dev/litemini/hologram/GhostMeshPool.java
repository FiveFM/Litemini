package dev.litemini.hologram;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.TlsfAllocator;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Packs ghost section meshes into shared GPU vertex heaps using Blaze3D's TLSF allocator.
 * When a section has both solid and cutout geometry, both are packed into one allocation and
 * uploaded in a single transfer so each section pays at most one allocator call and one GPU barrier.
 */
final class GhostMeshPool implements AutoCloseable {
	private static final int VERTEX_SIZE = DefaultVertexFormat.BLOCK.getVertexSize();
	private static final int INITIAL_HEAP_SIZE = 8 * 1024 * 1024;
	private static final int MAX_HEAP_SIZE = 64 * 1024 * 1024;
	private static final int MAX_POOLED_BYTES = 8 * 1024 * 1024;

	private static final class VertexHeap extends TlsfAllocator.Heap {
		final GpuBuffer buffer;
		final TlsfAllocator allocator;

		private VertexHeap(GpuDevice device, int size, int index) {
			super(size);
			this.buffer = device.createBuffer(() -> "Litemini ghosts heap " + index, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, size);
			this.allocator = new TlsfAllocator(this);
		}
	}

	/** Holds the uploaded solid and/or cutout ghost slices for one section, backed by a single allocation. */
	static final class SectionMeshes implements AutoCloseable {
		private final @Nullable GhostMeshPool pool;
		private TlsfAllocator.@Nullable Allocation allocation;
		private @Nullable GpuBuffer solidBuffer;
		private final int solidBaseVertex;
		private final int solidIndexCount;
		private @Nullable GpuBuffer cutoutBuffer;
		private final int cutoutBaseVertex;
		private final int cutoutIndexCount;
		private final boolean ownsBuffers;

		private SectionMeshes(
			@Nullable GhostMeshPool pool,
			TlsfAllocator.@Nullable Allocation allocation,
			@Nullable GpuBuffer solidBuffer,
			int solidBaseVertex,
			int solidIndexCount,
			@Nullable GpuBuffer cutoutBuffer,
			int cutoutBaseVertex,
			int cutoutIndexCount,
			boolean ownsBuffers
		) {
			this.pool = pool;
			this.allocation = allocation;
			this.solidBuffer = solidBuffer;
			this.solidBaseVertex = solidBaseVertex;
			this.solidIndexCount = solidIndexCount;
			this.cutoutBuffer = cutoutBuffer;
			this.cutoutBaseVertex = cutoutBaseVertex;
			this.cutoutIndexCount = cutoutIndexCount;
			this.ownsBuffers = ownsBuffers;
		}

		@Nullable GpuBuffer solidBuffer() {
			return solidBuffer;
		}

		int solidBaseVertex() {
			return solidBaseVertex;
		}

		int solidIndexCount() {
			return solidIndexCount;
		}

		@Nullable GpuBuffer cutoutBuffer() {
			return cutoutBuffer;
		}

		int cutoutBaseVertex() {
			return cutoutBaseVertex;
		}

		int cutoutIndexCount() {
			return cutoutIndexCount;
		}

		int totalIndexCount() {
			return solidIndexCount + cutoutIndexCount;
		}

		@Override
		public void close() {
			if (pool != null && allocation != null) {
				pool.free(allocation);
				allocation = null;
			} else if (ownsBuffers) {
				if (solidBuffer != null) {
					solidBuffer.close();
				}

				if (cutoutBuffer != null) {
					cutoutBuffer.close();
				}
			}

			solidBuffer = null;
			cutoutBuffer = null;
		}
	}

	private final List<VertexHeap> heaps = new ArrayList<>();
	private @Nullable ByteBuffer combineScratch;

	@Nullable SectionMeshes upload(@Nullable MeshData solid, @Nullable MeshData cutout) {
		if (solid == null && cutout == null) {
			return null;
		}

		if (solid != null && cutout == null) {
			return uploadSingle(solid, true);
		}

		if (solid == null) {
			return uploadSingle(cutout, false);
		}

		ByteBuffer solidVerts = solid.vertexBuffer();
		ByteBuffer cutoutVerts = cutout.vertexBuffer();
		int solidBytes = solidVerts.remaining();
		int cutoutBytes = cutoutVerts.remaining();
		int totalBytes = solidBytes + cutoutBytes;

		if (totalBytes > MAX_POOLED_BYTES) {
			return uploadStandalonePair(solid, cutout);
		}

		TlsfAllocator.Allocation allocation = allocate(totalBytes);

		if (allocation == null) {
			return uploadStandalonePair(solid, cutout);
		}

		ByteBuffer combined = scratch(totalBytes);
		long dst = MemoryUtil.memAddress(combined);
		MemoryUtil.memCopy(MemoryUtil.memAddress(solidVerts), dst, solidBytes);
		MemoryUtil.memCopy(MemoryUtil.memAddress(cutoutVerts), dst + solidBytes, cutoutBytes);
		ByteBuffer slice = MemoryUtil.memByteBuffer(dst, totalBytes);

		VertexHeap heap = (VertexHeap) allocation.getHeap();
		long offset = allocation.getOffsetFromHeap();
		RenderSystem.getDevice().createCommandEncoder().writeToBuffer(heap.buffer.slice(offset, totalBytes), slice);
		int baseVertex = (int) (offset / VERTEX_SIZE);
		int cutoutBaseVertex = baseVertex + solidBytes / VERTEX_SIZE;
		return new SectionMeshes(
			this,
			allocation,
			heap.buffer,
			baseVertex,
			solid.drawState().indexCount(),
			heap.buffer,
			cutoutBaseVertex,
			cutout.drawState().indexCount(),
			false
		);
	}

	private SectionMeshes uploadSingle(MeshData data, boolean isSolid) {
		ByteBuffer vertices = data.vertexBuffer();
		int bytes = vertices.remaining();
		int indexCount = data.drawState().indexCount();

		if (bytes <= MAX_POOLED_BYTES) {
			TlsfAllocator.Allocation allocation = allocate(bytes);

			if (allocation != null) {
				VertexHeap heap = (VertexHeap) allocation.getHeap();
				long offset = allocation.getOffsetFromHeap();
				RenderSystem.getDevice().createCommandEncoder().writeToBuffer(heap.buffer.slice(offset, bytes), vertices);
				int baseVertex = (int) (offset / VERTEX_SIZE);
				return isSolid
					? new SectionMeshes(this, allocation, heap.buffer, baseVertex, indexCount, null, 0, 0, false)
					: new SectionMeshes(this, allocation, null, 0, 0, heap.buffer, baseVertex, indexCount, false);
			}
		}

		GpuBuffer standalone = RenderSystem.getDevice().createBuffer(() -> "Litemini hologram", GpuBuffer.USAGE_VERTEX, vertices);
		return isSolid
			? new SectionMeshes(null, null, standalone, 0, indexCount, null, 0, 0, true)
			: new SectionMeshes(null, null, null, 0, 0, standalone, 0, indexCount, true);
	}

	private static SectionMeshes uploadStandalonePair(MeshData solid, MeshData cutout) {
		GpuDevice device = RenderSystem.getDevice();
		GpuBuffer solidBuf = device.createBuffer(() -> "Litemini hologram", GpuBuffer.USAGE_VERTEX, solid.vertexBuffer());
		GpuBuffer cutoutBuf = device.createBuffer(() -> "Litemini hologram", GpuBuffer.USAGE_VERTEX, cutout.vertexBuffer());
		return new SectionMeshes(null, null, solidBuf, 0, solid.drawState().indexCount(), cutoutBuf, 0, cutout.drawState().indexCount(), true);
	}

	private ByteBuffer scratch(int bytes) {
		if (combineScratch == null || combineScratch.capacity() < bytes) {
			if (combineScratch != null) {
				MemoryUtil.memFree(combineScratch);
			}

			combineScratch = MemoryUtil.memAlloc(Math.max(bytes, 1 << 17));
		}

		return combineScratch;
	}

	private TlsfAllocator.@Nullable Allocation allocate(int bytes) {
		for (int i = 0; i < heaps.size(); i++) {
			TlsfAllocator.Allocation allocation = heaps.get(i).allocator.allocate(bytes, VERTEX_SIZE);

			if (allocation != null) {
				return allocation;
			}
		}

		int size = Math.max(bytes + VERTEX_SIZE, Math.min(MAX_HEAP_SIZE, INITIAL_HEAP_SIZE << Math.min(heaps.size(), 3)));
		VertexHeap heap = new VertexHeap(RenderSystem.getDevice(), size, heaps.size());
		heaps.add(heap);
		return heap.allocator.allocate(bytes, VERTEX_SIZE);
	}

	void free(TlsfAllocator.Allocation allocation) {
		VertexHeap heap = (VertexHeap) allocation.getHeap();
		heap.allocator.free(allocation);

		if (heap.allocator.isCompletelyFree() && heaps.remove(heap)) {
			heap.buffer.close();

			if (heaps.isEmpty() && combineScratch != null) {
				MemoryUtil.memFree(combineScratch);
				combineScratch = null;
			}
		}
	}

	@Override
	public void close() {
		for (int i = 0; i < heaps.size(); i++) {
			heaps.get(i).buffer.close();
		}

		heaps.clear();

		if (combineScratch != null) {
			MemoryUtil.memFree(combineScratch);
			combineScratch = null;
		}
	}
}
