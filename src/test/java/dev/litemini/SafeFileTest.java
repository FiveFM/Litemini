package dev.litemini;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SafeFileTest {
	@TempDir
	Path folder;

	@Test
	void aFailedWriteLeavesTheOldFileAlone() throws IOException {
		Path file = folder.resolve("nested/settings.json");
		SafeFile.write(file, "old");
		assertThrows(IOException.class, () -> SafeFile.write(file, (SafeFile.Content) temporary -> {
			Files.writeString(temporary, "half of the n");
			throw new IOException("disk full");
		}));
		assertEquals("old", Files.readString(file));
		SafeFile.write(file, "new");
		assertEquals("new", Files.readString(file));

		try (var files = Files.list(file.getParent())) {
			assertEquals(1, files.count(), "no temporary files left behind");
		}
	}
}
