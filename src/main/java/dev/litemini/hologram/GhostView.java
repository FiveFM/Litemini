package dev.litemini.hologram;

import org.jspecify.annotations.Nullable;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;

/** One section of the schematic plus a one-block border, shown to Minecraft's model code as if it were a fully lit world. */
final class GhostView implements BlockAndTintGetter {
	static final int SIDE = 18;
	private static final BlockState AIR = Blocks.AIR.defaultBlockState();

	private final ClientLevel level;
	private final BlockState[] states;
	private final int minX;
	private final int minY;
	private final int minZ;

	GhostView(ClientLevel level, BlockState[] states, int minX, int minY, int minZ) {
		this.level = level;
		this.states = states;
		this.minX = minX;
		this.minY = minY;
		this.minZ = minZ;
	}

	static int index(int x, int y, int z) {
		return (y * SIDE + z) * SIDE + x;
	}

	@Override
	public BlockState getBlockState(BlockPos pos) {
		int x = pos.getX() - minX;
		int y = pos.getY() - minY;
		int z = pos.getZ() - minZ;
		boolean inside = x >= 0 && y >= 0 && z >= 0 && x < SIDE && y < SIDE && z < SIDE;
		return inside ? states[index(x, y, z)] : AIR;
	}

	@Override
	public FluidState getFluidState(BlockPos pos) {
		return getBlockState(pos).getFluidState();
	}

	@Override
	public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
		return null;
	}

	@Override
	public int getBrightness(LightLayer layer, BlockPos pos) {
		return 15;
	}

	@Override
	public int getRawBrightness(BlockPos pos, int darkening) {
		return 15;
	}

	@Override
	public LevelLightEngine getLightEngine() {
		return LevelLightEngine.EMPTY;
	}

	@Override
	public CardinalLighting cardinalLighting() {
		return CardinalLighting.DEFAULT;
	}

	@Override
	public int getBlockTint(BlockPos pos, ColorResolver color) {
		return level.getBlockTint(pos, color);
	}

	@Override
	public int getHeight() {
		return level.getHeight();
	}

	@Override
	public int getMinY() {
		return level.getMinY();
	}
}
