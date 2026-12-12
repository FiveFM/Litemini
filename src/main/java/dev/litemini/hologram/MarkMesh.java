package dev.litemini.hologram;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import org.jspecify.annotations.Nullable;

import net.minecraft.core.Direction;

/** Coloured boxes over blocks that need attention. Faces between two equal marks are left out. */
final class MarkMesh {
	static final int WRONG_BLOCK = 1;
	static final int WRONG_STATE = 2;
	static final int GHOST = 3;

	private static final int[] FILL = {0, 0x4DFF4D4D, 0x4DFFB02E, 0x1F5CC8FF};
	private static final int[] EDGE = {0, 0xD9FF4D4D, 0xD9FFB02E, 0x805CC8FF};
	/** Just enough to keep the box from flickering against the block it surrounds. */
	private static final float GROW = 0.003F;
	private static final float EDGE_WIDTH = 0.035F;

	private static final Direction[] DIRECTIONS = Direction.values();

	private MarkMesh() {
	}

	static @Nullable MeshData build(byte[] marks, int minY, int maxY, BufferBuilder builder) {
		for (int y = minY; y <= maxY; y++) {
			int yOffset = y << 8;

			for (int z = 0; z < 16; z++) {
				int yzOffset = yOffset | z << 4;

				for (int x = 0; x < 16; x++) {
					int mark = marks[yzOffset | x];

					if (mark != 0) {
						for (Direction face : DIRECTIONS) {
							if (at(marks, x + face.getStepX(), y + face.getStepY(), z + face.getStepZ()) != mark) {
								face(builder, x, y, z, face, mark);
							}
						}
					}
				}
			}
		}

		return builder.build();
	}

	private static int at(byte[] marks, int x, int y, int z) {
		boolean inside = x >= 0 && y >= 0 && z >= 0 && x < 16 && y < 16 && z < 16;
		return inside ? marks[y << 8 | z << 4 | x] : 0;
	}

	private static void face(BufferBuilder builder, int x, int y, int z, Direction face, int mark) {
		float w = EDGE_WIDTH;
		quad(builder, x, y, z, face, 0, 0, 1, 1, FILL[mark]);
		quad(builder, x, y, z, face, 0, 0, 1, w, EDGE[mark]);
		quad(builder, x, y, z, face, 0, 1 - w, 1, 1, EDGE[mark]);
		quad(builder, x, y, z, face, 0, w, w, 1 - w, EDGE[mark]);
		quad(builder, x, y, z, face, 1 - w, w, 1, 1 - w, EDGE[mark]);
	}

	/** A rectangle on one face of a block, given in that face's own 0..1 coordinates. */
	private static void quad(BufferBuilder builder, int x, int y, int z, Direction face, float u0, float v0, float u1, float v1, int color) {
		vertex(builder, x, y, z, face, u0, v0, color);
		vertex(builder, x, y, z, face, u0, v1, color);
		vertex(builder, x, y, z, face, u1, v1, color);
		vertex(builder, x, y, z, face, u1, v0, color);
	}

	private static void vertex(BufferBuilder builder, int x, int y, int z, Direction face, float u, float v, int color) {
		float depth = face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 + GROW : -GROW;

		switch (face.getAxis()) {
			case X -> builder.addVertex(x + depth, y + u, z + v).setColor(color);
			case Y -> builder.addVertex(x + u, y + depth, z + v).setColor(color);
			case Z -> builder.addVertex(x + u, y + v, z + depth).setColor(color);
		}
	}
}
