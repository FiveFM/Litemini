package dev.litemini.schematic;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import dev.litemini.MinecraftTest;

class PackedStatesTest extends MinecraftTest {
	@ParameterizedTest
	@ValueSource(ints = {2, 3, 4, 5, 7, 11, 13, 16, 31, 32})
	void readsBackWhatWasWrittenInAnyOrder(int bits) {
		int size = 1000;
		int[] expected = new int[size];
		PackedStates states = new PackedStates(bits, size);
		Random random = new Random(bits);

		for (int round = 0; round < 3 * size; round++) {
			int index = random.nextInt(size);
			expected[index] = (int) (random.nextLong() & (1L << bits) - 1L);
			states.set(index, expected[index]);
		}

		for (int i = 0; i < size; i++) {
			assertEquals(expected[i], states.get(i), "index " + i);
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {2, 3, 4, 5, 7, 11, 13, 16})
	void histogramCountsAndValidatesAllEntries(int bits) {
		int paletteSize = Math.min(20, (1 << bits) - 1);
		// Include sparse runs of all-zero 64-bit words and straddling boundaries.
		int size = 257;
		int[] expected = new int[paletteSize];
		PackedStates states = new PackedStates(bits, size);
		Random random = new Random(bits * 31L);

		for (int i = 0; i < size; i++) {
			int value = i >= 64 && i < 160 ? 0 : random.nextInt(paletteSize);
			states.set(i, value);
			expected[value]++;
		}

		assertArrayEquals(expected, states.histogram(paletteSize));

		// Mutating invalidates the cached histogram.
		int old = states.get(10);
		int replacement = (old + 1) % paletteSize;
		states.set(10, replacement);
		expected[old]--;
		expected[replacement]++;
		assertArrayEquals(expected, states.histogram(paletteSize));

		// An out-of-range palette index returns null.
		states.set(size - 1, paletteSize);
		assertNull(states.histogram(paletteSize));
	}

	@ParameterizedTest
	@ValueSource(ints = {2, 3, 4, 5, 7, 11, 16})
	void repackPreservesEveryEntryAcrossZeroRuns(int bits) {
		int size = 300;
		PackedStates states = new PackedStates(bits, size);
		Random random = new Random(bits * 17L);

		for (int i = 0; i < size; i++) {
			if (i < 96 || i >= 200) {
				states.set(i, (int) (random.nextLong() & (1L << bits) - 1L));
			}
		}

		PackedStates wider = states.repack(bits + 1);

		for (int i = 0; i < size; i++) {
			assertEquals(states.get(i), wider.get(i), "index " + i);
		}
	}

	@ParameterizedTest
	@ValueSource(ints = {2, 3, 4, 5, 7})
	void fillRunMatchesDirectLookups(int bits) {
		BlockState air = Blocks.AIR.defaultBlockState();
		BlockState[] palette = {air, Blocks.STONE.defaultBlockState(), Blocks.DIRT.defaultBlockState(), Blocks.GLASS.defaultBlockState()};
		int size = 200;
		PackedStates states = new PackedStates(bits, size);
		Random random = new Random(bits * 53L);

		for (int i = 0; i < size; i++) {
			// Leave indices 64..127 all air to exercise zero-word skipping.
			if (i < 64 || i >= 128) {
				states.set(i, random.nextInt(palette.length));
			}
		}

		BlockState[] out = new BlockState[30];
		Arrays.fill(out, air);
		assertFalse(states.fillRun(70, 20, palette, true, out, 3));

		for (int start : new int[] {0, 1, 15, 55, 118, 182}) {
			int count = 18;
			Arrays.fill(out, air);
			boolean any = states.fillRun(start, count, palette, true, out, 2);
			boolean expectedAny = false;

			for (int i = 0; i < count; i++) {
				BlockState wanted = palette[states.get(start + i)];
				expectedAny |= !wanted.isAir();
				assertEquals(wanted, out[2 + i], "start=" + start + " i=" + i);
			}

			assertEquals(expectedAny, any);
		}

		// Also works when palette[0] is not air.
		BlockState[] nonAirPalette = {Blocks.STONE.defaultBlockState(), air, Blocks.DIRT.defaultBlockState(), Blocks.GLASS.defaultBlockState()};
		Arrays.fill(out, air);
		assertTrue(states.fillRun(70, 10, nonAirPalette, false, out, 0));

		for (int i = 0; i < 10; i++) {
			assertEquals(Blocks.STONE.defaultBlockState(), out[i]);
		}
	}

	@Test
	void usesAtLeastTwoBits() {
		assertEquals(2, PackedStates.bitsForPalette(1));
		assertEquals(2, PackedStates.bitsForPalette(4));
		assertEquals(3, PackedStates.bitsForPalette(5));
		assertEquals(4, PackedStates.bitsForPalette(16));
		assertEquals(5, PackedStates.bitsForPalette(17));
	}

	@Test
	void rejectsTruncatedData() {
		assertThrows(IllegalArgumentException.class, () -> new PackedStates(4, 100, new long[6]));
	}
}
