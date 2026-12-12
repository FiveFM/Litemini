package dev.litemini.hologram;

import java.util.List;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import it.unimi.dsi.fastutil.objects.Reference2IntMap;
import it.unimi.dsi.fastutil.objects.Reference2IntMaps;
import org.jspecify.annotations.Nullable;

import net.minecraft.core.SectionPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.AABB;

import dev.litemini.placement.Placement;

/** The part of a hologram inside one 16x16x16 section. Only touched on the client thread. */
final class GhostSection {
	final GhostPlacement owner;
	final SectionPos pos;
	final AABB box;
	/** The world or the schematic changed since the last build started. */
	boolean dirty = true;
	boolean building;
	/** Incremented whenever the world inside this section changes, so layer switches can skip recounting. */
	int worldVersion = 1;
	int countedVersion;
	/** The height of the only layer in the last build that was started, or {@link Placement#ALL_LAYERS}. */
	int builtY = Placement.ALL_LAYERS;
	/** The same for the meshes there are now. */
	int meshY = Placement.ALL_LAYERS;
	/** Compared with the world at least once, so its counts mean something. */
	boolean seen;
	Reference2IntMap<Item> placedItems = Reference2IntMaps.emptyMap();
	List<SectionBuild.Special> specials = List.of();
	int missing;
	int wrong;
	GhostMeshPool.@Nullable SectionMeshes ghosts;
	@Nullable Mesh marks;

	GhostSection(GhostPlacement owner, SectionPos pos) {
		this.owner = owner;
		this.pos = pos;
		this.box = new AABB(pos.minBlockX(), pos.minBlockY(), pos.minBlockZ(), pos.maxBlockX() + 1, pos.maxBlockY() + 1, pos.maxBlockZ() + 1);
	}

	boolean hasMeshes() {
		return ghosts != null || marks != null || !specials.isEmpty();
	}

	int ghostIndexCount() {
		return ghosts == null ? 0 : ghosts.totalIndexCount();
	}

	void show(SectionBuild.Result result, GhostMeshPool meshPool, boolean uploadMeshes) {
		freeMeshes();

		if (uploadMeshes) {
			ghosts = meshPool.upload(result.solidGhosts, result.cutoutGhosts);
			marks = Mesh.uploadStandalone(result.marks);
			specials = result.specials.isEmpty() ? List.of() : List.copyOf(result.specials);
		}

		meshY = result.shownY;

		if (result.hasCounts) {
			placedItems = result.placedItems.isEmpty() ? Reference2IntMaps.emptyMap() : result.placedItems;
			missing = result.missing;
			wrong = result.wrong;
			countedVersion = result.worldVersion;
			seen = true;
		}
	}

	/** Gives the graphics memory back but keeps the counts, for when the player walks away. */
	void freeMeshes() {
		if (ghosts != null) {
			ghosts.close();
			ghosts = null;
		}

		if (marks != null) {
			marks.close();
			marks = null;
		}

		specials = List.of();
	}

	// @since 101
	record Mesh(GpuBuffer buffer, int indexCount) implements AutoCloseable {
		static @Nullable Mesh uploadStandalone(@Nullable MeshData data) {
			if (data == null) {
				return null;
			}

			GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Litemini hologram", GpuBuffer.USAGE_VERTEX, data.vertexBuffer());
			return new Mesh(buffer, data.drawState().indexCount());
		}

		@Override
		public void close() {
			buffer.close();
		}
	}
	/* @else
	record Mesh(java.nio.ByteBuffer buffer, int stride, int indexCount) implements AutoCloseable {
		static @Nullable Mesh uploadStandalone(@Nullable MeshData data) {
			if (data == null) return null;
			var vertices = data.vertexBuffer();
			var buffer = java.nio.ByteBuffer.allocate(vertices.remaining()).order(java.nio.ByteOrder.nativeOrder());
			buffer.put(vertices).flip();
			return new Mesh(buffer, data.drawState().format().getVertexSize(), data.drawState().indexCount());
		}

		@Override
		public void close() {
			// Heap storage is reclaimed with the section.
		}
	}
	@end */
}
