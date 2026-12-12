package dev.litemini.test;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.CompletableFuture;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestDedicatedServerContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.Litemini;
import dev.litemini.placement.Placement;
import dev.litemini.placement.Transform;
import dev.litemini.schematic.LitematicFile;
import dev.litemini.schematic.RegionBuilder;
import dev.litemini.schematic.Schematic;

final class Helper {
	private Helper() {
	}

	/** Copies a test file into the game's schematics folder. */
	static Path schematic(String name) {
		Path target = Litemini.get().placements().schematicFolder().resolve(name);

		try (InputStream in = Helper.class.getResourceAsStream("/" + name)) {
			Files.createDirectories(target.getParent());
			Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
			return target;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Saves a test build in the game's schematics folder. */
	static Path write(String name, RegionBuilder builder) {
		Path file = Litemini.get().placements().schematicFolder().resolve(name + LitematicFile.EXTENSION);

		try {
			Files.createDirectories(file.getParent());
			LitematicFile.write(Schematic.of(name, "", List.of(builder.build("Main"))), file);
			return file;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	static Placement load(ClientGameTestContext context, Path file, BlockPos origin, Rotation rotation) {
		return await(context, context.computeOnClient(
			minecraft -> Litemini.get().placements().load(file, minecraft.level.dimension(), schematic -> new Transform(origin, rotation))
		));
	}

	/** A server on a port nobody uses, that only this computer can reach. */
	static TestDedicatedServerContext startServer(ClientGameTestContext context) {
		Properties properties = new Properties();

		try (ServerSocket socket = new ServerSocket(0)) {
			properties.setProperty("server-port", Integer.toString(socket.getLocalPort()));
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}

		properties.setProperty("server-ip", "127.0.0.1");
		return context.worldBuilder().createServer(properties);
	}

	static <T> T await(ClientGameTestContext context, CompletableFuture<T> future) {
		context.waitFor(minecraft -> future.isDone(), 600);
		return future.join();
	}

	static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
