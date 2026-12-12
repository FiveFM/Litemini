package dev.litemini.web;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.joml.Vector4f;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.Util;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/** Pictures of items exactly as they look in the inventory, drawn once by the game and kept as PNG files in memory. */
final class ItemIcons {
	private static final int SIZE = 64;
	private static final int FULL_BRIGHT = 15728880;

	/** The page asks every second, and an icon that failed will most likely fail again right away. */
	private static final long RETRY_NANOS = 10_000_000_000L;

	private record Attempt(CompletableFuture<byte[]> icon, long startedAt) {
	}

	private final Map<Item, Attempt> icons = new ConcurrentHashMap<>();
	private final Function<Item, CompletableFuture<byte[]>> artist;
	private final LongSupplier clock;
	private volatile long version = System.currentTimeMillis();

	ItemIcons() {
		this(
			item -> CompletableFuture.supplyAsync(() -> draw(item), Minecraft.getInstance())
				.thenCompose(image -> image)
				.thenApplyAsync(ItemIcons::toPng, Util.ioPool()),
			System::nanoTime
		);
	}

	ItemIcons(Function<Item, CompletableFuture<byte[]>> artist, LongSupplier clock) {
		this.artist = artist;
		this.clock = clock;
	}

	/** Can be called from any thread. An icon that couldn't be drawn is tried again a little later. */
	CompletableFuture<byte[]> get(Item item) {
		return icons.compute(item, (wanted, known) -> {
			long now = clock.getAsLong();
			boolean retry = known != null && known.icon.isCompletedExceptionally() && now - known.startedAt >= RETRY_NANOS;
			return known == null || retry ? new Attempt(artist.apply(wanted), now) : known;
		}).icon();
	}

	/** Different after every {@link #clear}, also between two runs of the game, so browsers know when to ask again. */
	long version() {
		return version;
	}

	/** Called on the client thread. */
	void clear() {
		icons.clear();
		// Two clears can come within the same millisecond.
		version = Math.max(version + 1, System.currentTimeMillis());
	}

	private static CompletableFuture<NativeImage> draw(Item item) {
		Minecraft minecraft = Minecraft.getInstance();
		ItemStackRenderState state = new ItemStackRenderState();
		minecraft.getItemModelResolver().updateForTopItem(state, new ItemStack(item), ItemDisplayContext.GUI, minecraft.level, null, 0);

		GpuDevice device = RenderSystem.getDevice();
		int usage = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;

		try (
			GpuTexture color = device.createTexture("Litemini icon", usage, GpuFormat.RGBA8_UNORM, SIZE, SIZE, 1, 1);
			GpuTextureView colorView = device.createTextureView(color);
			GpuTexture depth = device.createTexture("Litemini icon depth", usage, GpuFormat.D32_FLOAT, SIZE, SIZE, 1, 1);
			GpuTextureView depthView = device.createTextureView(depth);
			ProjectionMatrixBuffer projectionBuffer = new ProjectionMatrixBuffer("Litemini icon")
		) {
			device.createCommandEncoder().clearColorAndDepthTextures(color, new Vector4f(0, 0, 0, 0), depth, 0);
			Projection projection = new Projection();
			projection.setupOrtho(-1000, 1000, SIZE, SIZE, true);
			RenderSystem.backupProjectionMatrix();
			RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.ORTHOGRAPHIC);
			minecraft.gameRenderer.lighting().setupFor(state.usesBlockLight() ? Lighting.Entry.ITEMS_3D : Lighting.Entry.ITEMS_FLAT);

			PoseStack pose = new PoseStack();
			pose.translate(SIZE / 2F, SIZE / 2F, 0);
			pose.scale(SIZE, -SIZE, SIZE);
			SubmitNodeStorage nodes = new SubmitNodeStorage();
			state.submit(pose, nodes, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);

			// @since 103
			try (
				FeatureRenderDispatcher.PreparedFrame frame = minecraft.gameRenderer.featureRenderDispatcher().prepareFrame(nodes);
				RenderPass pass = device.createCommandEncoder().createRenderPass(() -> "Litemini icon", colorView, Optional.empty(), depthView, OptionalDouble.empty())
			) {
				RenderSystem.bindDefaultUniforms(pass);
				FeatureRenderDispatcher.renderAllFeatures(pass, frame);
			}

			RenderSystem.restoreProjectionMatrix();
			/* @else
			var previousColor = RenderSystem.outputColorTextureOverride;
			var previousDepth = RenderSystem.outputDepthTextureOverride;
			RenderSystem.outputColorTextureOverride = colorView;
			RenderSystem.outputDepthTextureOverride = depthView;
			try {
				minecraft.gameRenderer.featureRenderDispatcher().renderAllFeatures(nodes);
			} finally {
				RenderSystem.outputColorTextureOverride = previousColor;
				RenderSystem.outputDepthTextureOverride = previousDepth;
				RenderSystem.restoreProjectionMatrix();
			}
			@end */
			return download(device, color);
		}
	}

	private static CompletableFuture<NativeImage> download(GpuDevice device, GpuTexture texture) {
		CompletableFuture<NativeImage> result = new CompletableFuture<>();
		GpuBuffer buffer = device.createBuffer(() -> "Litemini icon download", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, SIZE * SIZE * 4);
		device.createCommandEncoder().copyTextureToBuffer(texture, buffer, 0, () -> {
			NativeImage image = new NativeImage(SIZE, SIZE, false);

			try (GpuBufferSlice.MappedView view = buffer.map(true, false)) {
				for (int y = 0; y < SIZE; y++) {
					for (int x = 0; x < SIZE; x++) {
						image.setPixelABGR(x, SIZE - y - 1, view.data().getInt((x + y * SIZE) * 4));
					}
				}
			}

			buffer.close();
			result.complete(image);
		}, 0);
		return result;
	}

	private static byte[] toPng(NativeImage image) {
		try (image) {
			Path file = Files.createTempFile("litemini-icon", ".png");

			try {
				image.writeToFile(file);
				return Files.readAllBytes(file);
			} finally {
				Files.delete(file);
			}
		} catch (IOException e) {
			throw new CompletionException(e);
		}
	}
}
