package dev.litemini.schematic;

import org.jspecify.annotations.Nullable;

import net.minecraft.world.level.block.state.BlockState;

/**
 * Palette indices packed tightly into longs, with entries allowed to straddle two longs.
 * This is the exact layout of "BlockStates" in a .litematic file, so loading needs no conversion.
 */
public final class PackedStates {
	private final long[] data;
	private final int bits;
	private final long mask;
	private final int size;
	private volatile int cachedPaletteSize;
	private volatile int @Nullable [] cachedHistogram;

	public PackedStates(int bits, int size) {
		this(bits, size, new long[longsFor(bits, size)]);
	}

	public PackedStates(int bits, int size, long[] data) {
		if (bits < 1 || bits > 32) {
			throw new IllegalArgumentException("Bits per entry out of range: " + bits);
		}

		if (data.length < longsFor(bits, size)) {
			throw new IllegalArgumentException("Expected " + longsFor(bits, size) + " longs for " + size + " blocks, got " + data.length);
		}

		this.bits = bits;
		this.size = size;
		this.mask = (1L << bits) - 1L;
		this.data = data;
	}

	/** Litematic files never use fewer than two bits per entry. */
	public static int bitsForPalette(int paletteSize) {
		return Math.max(2, Integer.SIZE - Integer.numberOfLeadingZeros(Math.max(0, paletteSize - 1)));
	}

	private static int longsFor(int bits, int size) {
		return Math.toIntExact(Math.ceilDiv((long) bits * size, 64L));
	}

	public int get(int index) {
		long bit = (long) index * bits;
		int word = (int) (bit >>> 6);
		int offset = (int) (bit & 63L);
		long value = data[word] >>> offset;

		if (offset + bits > 64) {
			value |= data[word + 1] << (64 - offset);
		}

		return (int) (value & mask);
	}

	public void set(int index, int value) {
		if (cachedHistogram != null) {
			cachedHistogram = null;
		}

		long bit = (long) index * bits;
		int word = (int) (bit >>> 6);
		int offset = (int) (bit & 63L);
		data[word] = data[word] & ~(mask << offset) | (value & mask) << offset;

		if (offset + bits > 64) {
			int written = 64 - offset;
			data[word + 1] = data[word + 1] & ~(mask >>> written) | (value & mask) >>> written;
		}
	}

	/**
	 * Counts how many times each palette entry appears, returning null if any index is outside {@code 0..paletteSize-1}.
	 * Cached while unmodified so file validation, block counting and the material list share a single scan.
	 */
	public int @Nullable [] histogram(int paletteSize) {
		int[] cached = cachedHistogram;

		if (cached != null && cachedPaletteSize == paletteSize) {
			return cached;
		}

		int[] counts = new int[paletteSize];
		int word = 0;
		int offset = 0;
		long current = size > 0 ? data[0] : 0L;

		for (int i = 0; i < size; i++) {
			if (paletteSize > 0 && current == 0L && 64 - offset >= bits) {
				int run = Math.min((64 - offset) / bits, size - i);
				counts[0] += run;
				i += run - 1;
				offset += run * bits;

				if (offset == 64) {
					word++;
					offset = 0;

					if (i + 1 < size) {
						current = data[word];
					}
				}

				continue;
			}

			long value = current >>> offset;
			int nextOffset = offset + bits;

			if (nextOffset >= 64) {
				word++;

				if (nextOffset > 64) {
					current = data[word];
					value |= current << (64 - offset);
				} else if (i + 1 < size) {
					current = data[word];
				}

				offset = nextOffset - 64;
			} else {
				offset = nextOffset;
			}

			int id = (int) (value & mask);

			if (id < 0 || id >= paletteSize) {
				return null;
			}

			counts[id]++;
		}

		cachedPaletteSize = paletteSize;
		cachedHistogram = counts;
		return counts;
	}

	/** Copies every entry into a wider packed array, skipping untouched all-zero words. */
	public PackedStates repack(int newBits) {
		PackedStates wider = new PackedStates(newBits, size);
		long[] dst = wider.data;
		long dstMask = mask & wider.mask;
		int word = 0;
		int offset = 0;
		long current = size > 0 ? data[0] : 0L;

		for (int i = 0; i < size; i++) {
			if (current == 0L && 64 - offset >= bits) {
				int run = Math.min((64 - offset) / bits, size - i);
				i += run - 1;
				offset += run * bits;

				if (offset == 64) {
					word++;
					offset = 0;

					if (i + 1 < size) {
						current = data[word];
					}
				}

				continue;
			}

			long value = current >>> offset;
			int nextOffset = offset + bits;

			if (nextOffset >= 64) {
				word++;

				if (nextOffset > 64) {
					current = data[word];
					value |= current << (64 - offset);
				} else if (i + 1 < size) {
					current = data[word];
				}

				offset = nextOffset - 64;
			} else {
				offset = nextOffset;
			}

			long entry = value & dstMask;

			if (entry != 0L) {
				long dstBit = (long) i * newBits;
				int dstWord = (int) (dstBit >>> 6);
				int dstOffset = (int) (dstBit & 63L);
				dst[dstWord] |= entry << dstOffset;

				if (dstOffset + newBits > 64) {
					dst[dstWord + 1] |= entry >>> (64 - dstOffset);
				}
			}
		}

		return wider;
	}

	/**
	 * Unpacks {@code count} consecutive entries into {@code out} starting at {@code outOffset}, skipping air.
	 * Returns whether any non-air block was written.
	 */
	public boolean fillRun(int startIndex, int count, BlockState[] palette, boolean zeroIsAir, BlockState[] out, int outOffset) {
		if (count <= 0) {
			return false;
		}

		long bit = (long) startIndex * bits;
		int word = (int) (bit >>> 6);
		int offset = (int) (bit & 63L);
		long current = data[word];
		boolean any = false;

		for (int i = 0; i < count; i++) {
			if (zeroIsAir && current == 0L && 64 - offset >= bits) {
				int run = Math.min((64 - offset) / bits, count - i);
				i += run - 1;
				offset += run * bits;

				if (offset == 64) {
					word++;
					offset = 0;

					if (i + 1 < count) {
						current = data[word];
					}
				}

				continue;
			}

			long value = current >>> offset;
			int nextOffset = offset + bits;

			if (nextOffset >= 64) {
				word++;

				if (nextOffset > 64) {
					current = data[word];
					value |= current << (64 - offset);
				} else if (i + 1 < count) {
					current = data[word];
				}

				offset = nextOffset - 64;
			} else {
				offset = nextOffset;
			}

			int id = (int) (value & mask);

			if (!zeroIsAir || id != 0) {
				BlockState state = palette[id];

				if (!state.isAir()) {
					out[outOffset + i] = state;
					any = true;
				}
			}
		}

		return any;
	}

	public int size() {
		return size;
	}

	public long[] data() {
		return data;
	}
}
