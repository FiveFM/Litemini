package dev.litemini.hologram;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import org.joml.Quaternionf;
import dev.litemini.tool.ToolOutlines;

/** Fabric's world rendering events were temporarily absent in 1.21.9. */
public final class RenderHook {
	private static HologramRenderer renderer;
	private static ToolOutlines outlines;

	private RenderHook() {}

	public static void install(HologramRenderer hologram, ToolOutlines tool) {
		renderer = hologram;
		outlines = tool;
	}

	public static void draw() {
		var client = Minecraft.getInstance();
		var camera = client.gameRenderer.getMainCamera();
		var pose = new PoseStack();
		pose.mulPose(camera.rotation().conjugate(new Quaternionf()));
		renderer.render(client, pose, camera.getPosition(), null, outlines);
	}
}
