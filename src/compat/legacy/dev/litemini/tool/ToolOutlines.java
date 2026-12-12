package dev.litemini.tool;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
// @since 11
import net.minecraft.client.renderer.rendertype.RenderTypes;
// @else
import net.minecraft.client.renderer.RenderType;
// @end
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import dev.litemini.gui.LiteminiScreen;
import dev.litemini.placement.Placements;

/** Selection and placement edges drawn on the same camera-relative stack as the hologram. */
public record ToolOutlines(SchematicTool tool, Placements placements, Selection selection) {
	public void draw(Minecraft mc, PoseStack stack, MultiBufferSource buffers, Vec3 camera) {
		if (!tool.active(mc) && !(mc.screen instanceof LiteminiScreen)) return;
		stack.pushPose();
		stack.translate(-camera.x, -camera.y, -camera.z);
		var lines = buffers.getBuffer(RenderTypes.lines());
		if (tool.mode() == SchematicTool.Mode.CREATE) {
			if (selection.box() != null) box(stack, lines, AABB.of(selection.box()), 0xff5cc8ff);
			if (selection.cornerA() != null) box(stack, lines, new AABB(selection.cornerA()), 0xff6fd08c);
			if (selection.cornerB() != null) box(stack, lines, new AABB(selection.cornerB()), 0xffffb02e);
		} else {
			for (var placement : placements.all()) {
				if (placement.dimension() != mc.level.dimension()) continue;
				var bounds = AABB.of(placement.placed().bounds());
				boolean selected = placement == placements.selected();
				int color = selected && !placement.locked() ? 0xff5cc8ff : 0xff9aa4b2;
				box(stack, lines, bounds, color);
				if (selected) {
					box(stack, lines, new AABB(placement.origin()), color);
					if (placement.oneLayer()) box(stack, lines, new AABB(bounds.minX, placement.shownY(), bounds.minZ,
						bounds.maxX, placement.shownY() + 1, bounds.maxZ), color);
				}
			}
		}
		stack.popPose();
	}

	private static void box(PoseStack stack, VertexConsumer lines, AABB bounds, int color) {
		var b = bounds.inflate(0.01);
		for (int start = 0; start < 8; start++) {
			for (int axis = 1; axis <= 4; axis *= 2) {
				if ((start & axis) != 0) continue;
				for (int end : new int[]{start, start | axis}) {
					lines.addVertex(stack.last().pose(), (float) ((end & 1) == 0 ? b.minX : b.maxX),
						(float) ((end & 2) == 0 ? b.minY : b.maxY), (float) ((end & 4) == 0 ? b.minZ : b.maxZ))
						.setColor(color).setNormal(stack.last(), axis == 1 ? 1 : 0, axis == 2 ? 1 : 0, axis == 4 ? 1 : 0)
						// @since 11
						.setLineWidth(2)
						// @end
						;
				}
			}
		}
	}
}
