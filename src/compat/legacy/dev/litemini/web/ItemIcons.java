package dev.litemini.web;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

import net.minecraft.client.Minecraft;
import net.minecraft.world.item.Item;

/** Loads PNGs from the active resource pack, using block particle textures for 3D items. */
final class ItemIcons {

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
			ItemIcons::load,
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

	private static CompletableFuture<byte[]> load(Item item) {
		Minecraft mc = Minecraft.getInstance();
		return CompletableFuture.supplyAsync(() -> {
			var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
			var resources = mc.getResourceManager();
			var icon = resources.getResource(key.withPath(path -> "textures/item/" + path + ".png"));
			if (icon.isEmpty() && item instanceof net.minecraft.world.item.BlockItem block) {
				var model = mc.getBlockRenderer().getBlockModel(block.getBlock().defaultBlockState());
				// @since 5
				var sprite = model.particleIcon();
				// @else
				var sprite = model.getParticleIcon();
				// @end
				icon = resources.getResource(sprite.contents().name().withPath(path -> "textures/" + path + ".png"));
			}
			return icon;
		}, mc).thenApplyAsync(icon -> {
			try (var stream = icon.orElseThrow().open()) {
				return stream.readAllBytes();
			} catch (IOException e) {
				throw new CompletionException(e);
			}
		});
	}
}
