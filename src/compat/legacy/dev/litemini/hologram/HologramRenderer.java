package dev.litemini.hologram;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Vec3i;
import net.minecraft.world.phys.Vec3;
// @since 11
import net.minecraft.client.renderer.rendertype.RenderTypes;
// @else
import net.minecraft.client.renderer.RenderType;
// @end
import dev.litemini.tool.ToolOutlines;

/** The 1.21 renderer reuses section geometry through vanilla's moving-block and debug render types. */
public final class HologramRenderer {
	private final Hologram hologram;
	private final ByteBufferBuilder scratch = new ByteBufferBuilder(1 << 18);
	private final MultiBufferSource.BufferSource buffers = MultiBufferSource.immediate(scratch);

	public HologramRenderer(Hologram hologram) {
		this.hologram = hologram;
	}

	public void register(Minecraft client, ToolOutlines outlines) {
		// @since 10
		net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents.END_MAIN.register(context ->
			render(client, context.matrices(), context.worldState().cameraRenderState.pos, null, outlines));
		// @end
		// @only 9
		RenderHook.install(this, outlines);
		// @end
		// @until 8
		net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.LAST.register(context ->
			render(client, context.matrixStack(), context.camera().getPosition(), context.frustum(), outlines));
		// @end
		net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> close());
	}

	private void close() {
		scratch.close();
	}

	public void render(Minecraft minecraft, PoseStack pose, Vec3 camera, Frustum frustum, ToolOutlines outlines) {
		hologram.update(minecraft);
		if (hologram.enabled()) {
			for (var entry : hologram.shown()) {
				if (!entry.getKey().visible()) continue;
				var view = entry.getValue();
				boolean moving = view.previous != null;
				var ghost = moving ? view.previous : view.current;
				var shift = moving ? Hologram.shift(ghost, view.current) : Vec3i.ZERO;
				for (GhostSection section : ghost.visibleSlice()) {
					if (!section.hasMeshes() || !ghost.drawable(section)) continue;
					var bounds = section.box.move(shift.getX(), shift.getY(), shift.getZ());
					if (frustum != null && !frustum.isVisible(bounds)) continue;
					pose.pushPose();
					pose.translate(bounds.minX - camera.x, bounds.minY - camera.y, bounds.minZ - camera.z);
					if (section.ghosts != null) {
						var output = buffers.getBuffer(RenderTypes.translucentMovingBlock());
						draw(section.ghosts.solid(), pose, output, true);
						draw(section.ghosts.cutout(), pose, output, true);
					}
					if (!moving && section.marks != null) {
						draw(section.marks, pose, buffers.getBuffer(RenderTypes.debugQuads()), false);
					}
					if (!section.specials.isEmpty() && bounds.distanceToSqr(camera) < 48 * 48) {
						for (var special : section.specials) {
							var pos = special.pos();
							pose.pushPose();
							pose.translate(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
							minecraft.getBlockRenderer().renderSingleBlock(special.state(), pose, buffers, 15728880, OverlayTexture.NO_OVERLAY);
							pose.popPose();
						}
					}
					pose.popPose();
				}
			}
		}
		outlines.draw(minecraft, pose, buffers, camera);
		buffers.endBatch();
	}

	private static void draw(GhostSection.Mesh mesh, PoseStack pose, VertexConsumer target, boolean textured) {
		if (mesh == null) return;
		var data = mesh.buffer();
		var matrix = pose.last().pose();
		// 1.21 BLOCK and POSITION_COLOR both begin with float XYZ and four RGBA bytes.
		for (int i = 0; i < data.limit(); i += mesh.stride()) {
			target.addVertex(matrix, data.getFloat(i), data.getFloat(i + 4), data.getFloat(i + 8))
				.setColor(data.get(i + 12) & 255, data.get(i + 13) & 255, data.get(i + 14) & 255, data.get(i + 15) & 255);
			if (textured) {
				target.setUv(data.getFloat(i + 16), data.getFloat(i + 20)).setLight(15728880)
					.setNormal(data.get(i + 28) / 127f, data.get(i + 29) / 127f, data.get(i + 30) / 127f);
			}
		}
	}
}
