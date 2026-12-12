package dev.litemini.hologram;

import com.mojang.blaze3d.vertex.MeshData;
import org.jspecify.annotations.Nullable;

/** On backends without the 26.3 heap layout, each section owns its vertex buffers. */
final class GhostMeshPool implements AutoCloseable {
	record SectionMeshes(GhostSection.@Nullable Mesh solid, GhostSection.@Nullable Mesh cutout) implements AutoCloseable {
		int totalIndexCount() {
			return (solid == null ? 0 : solid.indexCount()) + (cutout == null ? 0 : cutout.indexCount());
		}

		@Override
		public void close() {
			if (solid != null) solid.close();
			if (cutout != null) cutout.close();
		}
	}

	@Nullable SectionMeshes upload(@Nullable MeshData solid, @Nullable MeshData cutout) {
		if (solid == null && cutout == null) return null;
		var first = GhostSection.Mesh.uploadStandalone(solid);
		try {
			return new SectionMeshes(first, GhostSection.Mesh.uploadStandalone(cutout));
		} catch (RuntimeException | Error failure) {
			if (first != null) first.close();
			throw failure;
		}
	}

	@Override
	public void close() {
		// GhostSection frees both meshes before the world is released.
	}
}
