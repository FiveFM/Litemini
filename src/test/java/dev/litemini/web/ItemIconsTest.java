package dev.litemini.web;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import net.minecraft.world.item.Items;

import dev.litemini.MinecraftTest;

class ItemIconsTest extends MinecraftTest {
	private final AtomicInteger drawn = new AtomicInteger();
	private long now;

	@Test
	void anIconThatFailedIsTriedAgainLater() {
		ItemIcons icons = new ItemIcons(
			item -> drawn.incrementAndGet() == 1 ? CompletableFuture.failedFuture(new IllegalStateException("not now")) : CompletableFuture.completedFuture(new byte[] {1}),
			() -> now
		);
		assertTrue(icons.get(Items.STONE).isCompletedExceptionally());
		now += 1_000_000_000L;
		assertTrue(icons.get(Items.STONE).isCompletedExceptionally(), "not right away");
		assertEquals(1, drawn.get());

		now += 10_000_000_000L;
		assertArrayEquals(new byte[] {1}, icons.get(Items.STONE).join());
		now += 60_000_000_000L;
		icons.get(Items.STONE).join();
		assertEquals(2, drawn.get(), "drawn once more after it worked");
	}

	@Test
	void newPicturesGetANewVersion() {
		ItemIcons icons = new ItemIcons(item -> CompletableFuture.completedFuture(new byte[1]), () -> now);
		long first = icons.version();
		icons.clear();
		long second = icons.version();
		icons.clear();

		// Right after each other, within the same millisecond.
		assertNotEquals(first, second);
		assertNotEquals(second, icons.version());
	}
}
