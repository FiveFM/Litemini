package dev.litemini.hologram;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.FilterMode;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.Vec3i;
import net.minecraft.data.AtlasIds;
// @since 104
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.client.renderer.pipeline.RenderPipelines;
import net.minecraft.client.renderer.pipeline.variant.BlockRenderPipelineVariant;
import net.minecraft.client.renderer.pipeline.variant.DebugPrimitiveRenderPipelineVariant;
// @else
import net.minecraft.client.renderer.RenderPipelines;
// @end

/** Uses the game's block pipeline, avoiding dependencies on its version-specific terrain packing. */
public final class HologramRenderer {
	private final Hologram hologram;
	private final SpecialBlocks specials = new SpecialBlocks();
	private final List<Draw> blocks = new ArrayList<>();
	private final List<Draw> marks = new ArrayList<>();
	private int resetCount;

	private record Draw(GhostSection.Mesh mesh, GpuBufferSlice transform) {}

	public HologramRenderer(Hologram hologram) {
		this.hologram = hologram;
	}

	public static void registerPipelines() {
		// All pipelines belong to the game.
	}

	public void render(Minecraft minecraft, CameraRenderState camera) {
		if (resetCount != hologram.resetCount()) {
			specials.reset();
			resetCount = hologram.resetCount();
		}
		if (!hologram.enabled()) return;
		int maxIndices = 0;
		for (var entry : hologram.shown()) {
			if (!entry.getKey().visible()) continue;
			var view = entry.getValue();
			boolean moving = view.previous != null;
			var ghost = moving ? view.previous : view.current;
			var shift = moving ? Hologram.shift(ghost, view.current) : Vec3i.ZERO;
			int x = shift.getX(), y = shift.getY(), z = shift.getZ();
			for (var section : ghost.visibleSlice()) {
				if (!section.hasMeshes() || !ghost.drawable(section)) continue;
				if (!camera.cullFrustum.isVisible(moving ? section.box.move(x, y, z) : section.box)) continue;
				specials.add(section, x, y, z, camera.pos);
				var matrix = new Matrix4f(camera.viewRotationMatrix).translate(
					(float) (section.pos.minBlockX() + x - camera.pos.x),
					(float) (section.pos.minBlockY() + y - camera.pos.y),
					(float) (section.pos.minBlockZ() + z - camera.pos.z));
				var transform = RenderSystem.getDynamicUniforms().writeTransform(matrix, new Vector4f(1), new Vector3f(), new Matrix4f());
				if (section.ghosts != null) {
					if (section.ghosts.solid() != null) blocks.add(new Draw(section.ghosts.solid(), transform));
					if (section.ghosts.cutout() != null) blocks.add(new Draw(section.ghosts.cutout(), transform));
					maxIndices = Math.max(maxIndices, section.ghostIndexCount());
				}
				if (!moving && section.marks != null) {
					marks.add(new Draw(section.marks, transform));
					maxIndices = Math.max(maxIndices, section.marks.indexCount());
				}
			}
		}
		var target = minecraft.gameRenderer.mainRenderTarget();
		if (maxIndices > 0) {
			var quads = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
			var indices = quads.getBuffer(maxIndices);
			try (RenderPass pass = openPass("Litemini", target)) {
				pass.setIndexBuffer(indices, quads.type());
				if (!blocks.isEmpty()) {
					var atlas = minecraft.getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
					var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true);
					// @since 104
					var pipeline = RenderPipelines.block(new RenderPipelines.BlockParameters(BlockRenderPipelineVariant.TRANSLUCENT, null));
					pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
					pass.setUniform("Sampler0", atlas.getTexture().textureView(), sampler);
					pass.setUniform("Sampler2", minecraft.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
					// @else
					pass.setPipeline(RenderPipelines.TRANSLUCENT_BLOCK);
					pass.bindTexture("Sampler0", atlas.getTextureView(), sampler);
					pass.bindTexture("Sampler2", minecraft.gameRenderer.lightmap(), RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
					// @end
					draw(pass, blocks);
				}
				if (!marks.isEmpty()) {
					// @since 104
					var pipeline = RenderPipelines.debugPrimitive(new RenderPipelines.DebugPrimitiveParameters(DebugPrimitiveRenderPipelineVariant.QUADS, null));
					pass.setPipeline(RenderSystem.getCompiledPipeline(pipeline, pass.activeSubpass()));
					// @else
					pass.setPipeline(RenderPipelines.DEBUG_FILLED_BOX);
					// @end
					draw(pass, marks);
				}
			} finally {
				blocks.clear();
				marks.clear();
			}
		}
		specials.draw(minecraft, target);
	}

	static RenderPass openPass(String name, com.mojang.blaze3d.pipeline.RenderTarget target) {
		var pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(() -> name,
			// @since 104
			RenderPassLayouts.COLOR_DEPTH,
			// @end
			target.getColorTextureView(), Optional.empty(), target.getDepthTextureView(), OptionalDouble.empty());
		RenderSystem.bindDefaultUniforms(pass);
		return pass;
	}

	private static void draw(RenderPass pass, List<Draw> draws) {
		for (var draw : draws) {
			pass.setUniform("DynamicTransforms", draw.transform());
			// @since 102
			pass.setVertexBuffer(0, draw.mesh().buffer().slice());
			pass.drawIndexed(draw.mesh().indexCount(), 1, 0, 0, 0);
			// @else
			pass.setVertexBuffer(0, draw.mesh().buffer());
			pass.drawIndexed(0, 0, draw.mesh().indexCount(), 1);
			// @end
		}
	}
}
