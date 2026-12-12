package dev.litemini;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Writes the new version next to the old one first, so a crash or a full disk never costs what was already there. */
public final class SafeFile {
	@FunctionalInterface
	public interface Content {
		void writeTo(Path temporary) throws IOException;
	}

	private SafeFile() {
	}

	public static void write(Path file, String text) throws IOException {
		write(file, temporary -> Files.writeString(temporary, text));
	}

	public static void write(Path file, Content content) throws IOException {
		Files.createDirectories(file.getParent());
		Path temporary = file.resolveSibling(file.getFileName() + ".tmp");

		try {
			content.writeTo(temporary);
			Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
		} finally {
			Files.deleteIfExists(temporary);
		}
	}
}
