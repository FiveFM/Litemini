package dev.litemini;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import org.jspecify.annotations.Nullable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Every setting, kept in one small JSON file. Read when the game starts and saved on every change. */
public final class Config {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private transient Path file;
	private transient @Nullable Item cachedTool;
	private @Nullable String tool = "minecraft:stick";
	private boolean easyPlace;
	private boolean holograms = true;
	private boolean rotateInPlace = true;
	private boolean pasteClearsSpace;
	private boolean saveMobs;
	private boolean browserPage;
	private int browserPort;

	/** Also writes the file, so there is something to edit from the start, with every setting in it. */
	public static Config load(Path file) {
		Config config = read(file);
		config.file = file;
		config.save();
		return config;
	}

	private static Config read(Path file) {
		if (Files.exists(file)) {
			try {
				Config config = GSON.fromJson(Files.readString(file), Config.class);

				if (config != null) {
					return config;
				}
			} catch (IOException | JsonParseException e) {
				Litemini.LOGGER.error("Could not read {}, using the defaults", file, e);
				keepBroken(file);
			}
		}

		return new Config();
	}

	/** A typing mistake shouldn't cost someone the rest of their settings. */
	private static void keepBroken(Path file) {
		try {
			Files.copy(file, file.resolveSibling(file.getFileName() + ".broken"), StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			Litemini.LOGGER.error("Could not keep a copy of {}", file, e);
		}
	}

	private void save() {
		try {
			SafeFile.write(file, GSON.toJson(this));
		} catch (IOException e) {
			Litemini.LOGGER.error("Could not save {}", file, e);
		}
	}

	public Item tool() {
		Item resolved = cachedTool;

		if (resolved == null) {
			resolved = Optional.ofNullable(tool)
				.map(Identifier::tryParse)
				.flatMap(BuiltInRegistries.ITEM::getOptional)
				.filter(item -> item != Items.AIR)
				.orElse(Items.STICK);
			cachedTool = resolved;
		}

		return resolved;
	}

	public void setTool(Item item) {
		String id = BuiltInRegistries.ITEM.getKey(item).toString();

		if (!id.equals(tool)) {
			tool = id;
			cachedTool = item == Items.AIR ? Items.STICK : item;
			save();
		}
	}

	public boolean easyPlace() {
		return easyPlace;
	}

	public void setEasyPlace(boolean easyPlace) {
		if (this.easyPlace != easyPlace) {
			this.easyPlace = easyPlace;
			save();
		}
	}

	/** Whether holograms are drawn at all. Each schematic can also be hidden by itself. */
	public boolean holograms() {
		return holograms;
	}

	public void setHolograms(boolean holograms) {
		if (this.holograms != holograms) {
			this.holograms = holograms;
			save();
		}
	}

	/** Whether rotating keeps a schematic on its spot, rather than swinging it around its corner. */
	public boolean rotateInPlace() {
		return rotateInPlace;
	}

	public void setRotateInPlace(boolean rotateInPlace) {
		if (this.rotateInPlace != rotateInPlace) {
			this.rotateInPlace = rotateInPlace;
			save();
		}
	}

	public boolean pasteClearsSpace() {
		return pasteClearsSpace;
	}

	public void setPasteClearsSpace(boolean pasteClearsSpace) {
		if (this.pasteClearsSpace != pasteClearsSpace) {
			this.pasteClearsSpace = pasteClearsSpace;
			save();
		}
	}

	public boolean saveMobs() {
		return saveMobs;
	}

	public void setSaveMobs(boolean saveMobs) {
		if (this.saveMobs != saveMobs) {
			this.saveMobs = saveMobs;
			save();
		}
	}

	/** Whether the material list may be shown in a browser. When off, the mod never opens a port. */
	public boolean browserPage() {
		return browserPage;
	}

	public void setBrowserPage(boolean browserPage) {
		if (this.browserPage != browserPage) {
			this.browserPage = browserPage;
			save();
		}
	}

	/** The port the browser page used last time, or 0. Keeping it lets an open tab or bookmark work again. */
	public int browserPort() {
		return browserPort < 0 || browserPort > 65535 ? 0 : browserPort;
	}

	public void setBrowserPort(int browserPort) {
		if (this.browserPort != browserPort) {
			this.browserPort = browserPort;
			save();
		}
	}
}
