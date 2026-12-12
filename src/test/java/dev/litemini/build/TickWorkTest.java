package dev.litemini.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class TickWorkTest {
	@Test
	void aFailedCapturePreventsTheEdit() {
		TickWork work = new TickWork(100);
		List<String> calls = new ArrayList<>();
		var paste = work.addAfter(() -> {
			calls.add("capture");
			throw new IllegalStateException("Could not save block entity");
		}, () -> calls.add("paste"));
		work.tick();
		work.tick();
		assertTrue(paste.isCompletedExceptionally());
		assertEquals(List.of("capture"), calls);
	}
}
