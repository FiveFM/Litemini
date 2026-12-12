package dev.litemini.schematic;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.util.Locale;
import java.util.concurrent.CompletionException;

import net.minecraft.network.chat.Component;

/** A file that can't be used, for a reason the player can do something about. */
public final class UnreadableException extends IOException {
	public enum Reason {
		NOT_A_SCHEMATIC,
		TOO_OLD
	}

	private final Reason reason;

	UnreadableException(Reason reason, String details) {
		super(details);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}

	/** Tells the player why loading a file failed, as far as that is clear. */
	public static Component message(String name, Throwable error) {
		Throwable cause = error instanceof CompletionException && error.getCause() != null ? error.getCause() : error;

		if (cause instanceof NoSuchFileException) {
			return Component.translatable("litemini.load.failed.missing", name);
		}

		return cause instanceof UnreadableException unreadable
			? Component.translatable("litemini.load.failed." + unreadable.reason.name().toLowerCase(Locale.ROOT), name)
			: Component.translatable("litemini.load.failed", name);
	}
}
