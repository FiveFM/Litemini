package dev.litemini;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import net.minecraft.world.item.Items;

class ConfigTest extends MinecraftTest {
	@TempDir
	Path folder;

	@Test
	void theFileIsThereFromTheStartWithEverySetting() throws IOException {
		Path file = folder.resolve("litemini/config.json");
		Config.load(file);
		String text = Files.readString(file);

		for (String setting : new String[] {"tool", "easyPlace", "holograms", "rotateInPlace", "pasteClearsSpace", "saveMobs", "browserPage", "browserPort"}) {
			assertTrue(text.contains('"' + setting + '"'), setting + " is missing in " + text);
		}
	}

	@Test
	void everySettingIsStillThereNextTime() {
		Path file = folder.resolve("config.json");
		Config config = Config.load(file);
		config.setTool(Items.BLAZE_ROD);
		config.setEasyPlace(true);
		config.setHolograms(false);
		config.setRotateInPlace(false);
		config.setPasteClearsSpace(true);
		config.setSaveMobs(true);
		config.setBrowserPage(true);
		config.setBrowserPort(12345);

		Config again = Config.load(file);
		assertEquals(Items.BLAZE_ROD, again.tool());
		assertTrue(again.easyPlace());
		assertFalse(again.holograms());
		assertFalse(again.rotateInPlace());
		assertTrue(again.pasteClearsSpace());
		assertTrue(again.saveMobs());
		assertTrue(again.browserPage());
		assertEquals(12345, again.browserPort());
	}

	@Test
	void anOlderFileGetsTheNewSettings() throws IOException {
		Path file = folder.resolve("config.json");
		Files.writeString(file, "{\"tool\": \"minecraft:bone\", \"easyPlace\": true}");
		Config config = Config.load(file);
		assertEquals(Items.BONE, config.tool());
		assertTrue(config.easyPlace() && !config.browserPage() && config.holograms());
		assertTrue(Files.readString(file).contains("browserPage"));
	}

	@ParameterizedTest
	@ValueSource(strings = {"{\"tool\": null}", "{\"tool\": \"no such item\"}", "{\"tool\": \"minecraft:air\"}", "{\"browserPort\": 99999}", "{\"browserPort\": -1}", "null", ""})
	void nonsenseFallsBackToTheDefault(String text) throws IOException {
		Path file = folder.resolve("config.json");
		Files.writeString(file, text);
		Config config = Config.load(file);
		assertEquals(Items.STICK, config.tool());
		assertFalse(config.browserPage());
		assertEquals(0, config.browserPort());
	}

	@Test
	void aTypingMistakeDoesNotCostTheOldFile() throws IOException {
		Path file = folder.resolve("config.json");
		String mistake = "{\"tool\": \"minecraft:bone\" \"easyPlace\": true}";
		Files.writeString(file, mistake);
		Config.load(file);
		assertEquals(mistake, Files.readString(folder.resolve("config.json.broken")));
	}
}
