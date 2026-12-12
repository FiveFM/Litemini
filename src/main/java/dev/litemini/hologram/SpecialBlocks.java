package dev.litemini.hologram;

import java.util.List;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import org.jspecify.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderBuffers;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.block.BlockModelRenderState;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockDisplayContext;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Draws ghost chests, signs, beds and other blocks that have no normal model, using the game's own renderers for them. */
final class SpecialBlocks {
	/** They are drawn one by one, so only nearby ones are worth it. */
	private static final double RANGE = 48;
	private static final double RANGE_SQR = RANGE * RANGE;
	private static final int FULL_BRIGHT = 15728880;

	private final SubmitNodeStorage nodes = new SubmitNodeStorage();
	private final PoseStack poseStack = new PoseStack();
	/** Resolved model states are deterministic per BlockState until resource packs reload. */
	private final Reference2ObjectOpenHashMap<BlockState, BlockModelRenderState> resolved = new Reference2ObjectOpenHashMap<>();
	private @Nullable ModelManager modelManager;
	private @Nullable BlockModelResolver resolver;
	/** The game's own dispatcher is still busy with the world at this point. Made when the first such block shows up. */
	private @Nullable FeatureRenderDispatcher dispatcher;
	private @Nullable RenderBuffers buffers;
	private boolean any;

	void reset() {
		resolved.clear();
		modelManager = null;
		resolver = null;
	}

	void add(GhostSection section, int shiftX, int shiftY, int shiftZ, Vec3 camera) {
		List<SectionBuild.Special> specials = section.specials;

		if (specials.isEmpty()) {
			return;
		}

		// Skip the entire section when even its closest point is out of range.
		double minX = section.box.minX + shiftX;
		double minY = section.box.minY + shiftY;
		double minZ = section.box.minZ + shiftZ;
		double sdx = camera.x < minX ? minX - camera.x : camera.x > minX + 16 ? camera.x - (minX + 16) : 0;
		double sdy = camera.y < minY ? minY - camera.y : camera.y > minY + 16 ? camera.y - (minY + 16) : 0;
		double sdz = camera.z < minZ ? minZ - camera.z : camera.z > minZ + 16 ? camera.z - (minZ + 16) : 0;

		if (sdx * sdx + sdy * sdy + sdz * sdz >= RANGE_SQR) {
			return;
		}

		for (SectionBuild.Special special : specials) {
			double ox = special.pos().getX() + shiftX - camera.x;
			double oy = special.pos().getY() + shiftY - camera.y;
			double oz = special.pos().getZ() + shiftZ - camera.z;

			if (ox * ox + oy * oy + oz * oz < RANGE_SQR) {
				BlockModelRenderState state = stateFor(special.state());
				poseStack.pushPose();
				poseStack.translate(ox, oy, oz);
				state.submit(poseStack, nodes, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
				poseStack.popPose();
				any = true;
			}
		}
	}

	private BlockModelRenderState stateFor(BlockState blockState) {
		ModelManager current = Minecraft.getInstance().getModelManager();

		if (resolver == null || modelManager != current) {
			resolved.clear();
			modelManager = current;
			resolver = new BlockModelResolver(current);
		}

		BlockModelRenderState state = resolved.get(blockState);

		if (state == null) {
			state = new BlockModelRenderState();
			resolver.update(state, blockState, BlockDisplayContext.create());
			resolved.put(blockState, state);
		}

		return state;
	}

	void draw(Minecraft minecraft, RenderTarget target) {
		if (!any) {
			return;
		}

		any = false;

		// @since 103
		if (dispatcher == null) {
			buffers = new RenderBuffers(1);
			dispatcher = new FeatureRenderDispatcher(
				buffers, minecraft.getModelManager(), minecraft.getAtlasManager(), minecraft.font, minecraft.gameRenderer.gameRenderState()
			);
		} else {
			// Lets go of what the previous frame needed.
			buffers.endFrame();
		}

		try (
			FeatureRenderDispatcher.PreparedFrame frame = dispatcher.prepareFrame(nodes);
			RenderPass pass = HologramRenderer.openPass("Litemini special blocks", target)
		) {
			FeatureRenderDispatcher.renderAllFeatures(pass, frame);
		}
		// @end
		/* @only 102
		if (dispatcher == null) {
			buffers = new RenderBuffers(1);
			dispatcher = new FeatureRenderDispatcher(buffers, minecraft.getModelManager(), minecraft.getAtlasManager(),
				minecraft.font, minecraft.gameRenderer.gameRenderState());
		} else {
			buffers.endFrame();
		}
		dispatcher.renderAllFeatures(nodes);
		@end */
		/* @only 101
		if (dispatcher == null) {
			buffers = new RenderBuffers(1);
			dispatcher = new FeatureRenderDispatcher(nodes, minecraft.getModelManager(), buffers.bufferSource(), minecraft.getAtlasManager(),
				buffers.outlineBufferSource(), buffers.crumblingBufferSource(), minecraft.font, minecraft.gameRenderer.getGameRenderState());
		}
		dispatcher.renderAllFeatures();
		buffers.bufferSource().endBatch();
		nodes.clear();
		@end */
	}
}
