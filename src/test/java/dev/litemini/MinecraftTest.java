package dev.litemini;

import org.junit.jupiter.api.BeforeAll;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;

/** Loads the block and item registries, which most tests need. */
public abstract class MinecraftTest {
	@BeforeAll
	static void bootstrap() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}
}
