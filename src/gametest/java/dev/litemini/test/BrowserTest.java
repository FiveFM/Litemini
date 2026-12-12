package dev.litemini.test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;

import dev.litemini.Litemini;
import dev.litemini.gui.LiteminiScreen;

/** Opens the material list the way a browser does. Keeps everything it got in build/browser, to look at afterwards. */
public class BrowserTest implements FabricClientGameTest {
	private final HttpClient client = HttpClient.newHttpClient();

	@Override
	public void runTest(ClientGameTestContext context) {
		Path file = Helper.schematic("Ironworks.litematic");
		Path output = Path.of("..", "..", "browser");

		try (TestSingleplayerContext game = context.worldBuilder().create()) {
			game.getConnection().waitForChunksRender();
			context.getInput().resizeWindow(1280, 720);
			// Off by default: never listens until enabled under Settings.
			Helper.check(!Litemini.get().config().browserPage(), "Browser list should be off by default");
			context.runOnClient(minecraft -> Litemini.get().openMaterialsInBrowser());
			context.waitTicks(2);
			Helper.check(Litemini.get().config().browserPort() == 0, "Opening while off picked a port");
			context.setScreen(() -> new LiteminiScreen(LiteminiScreen.Tab.SETTINGS));
			context.waitTicks(3);
			Menu.click(context, "Material list in browser");
			Helper.check(Litemini.get().config().browserPage(), "The switch did not turn the browser list on");
			context.setScreen(() -> null);

			URI page = open(context);
			Helper.check(materials(context, page).isEmpty(), "There is a list without a schematic");

			Helper.load(context, file, new BlockPos(4, -60, 4), Rotation.NONE);
			game.getServer().runCommand("fill 4 -60 4 18 -58 17 minecraft:dark_oak_planks");
			game.getServer().runCommand("give @a minecraft:glass 64");
			game.getServer().runCommand("give @a minecraft:deepslate_bricks 30");
			context.waitTicks(40);
			JsonObject list = materials(context, page);
			Helper.check(list.get("name").getAsString().equals("Ironworks"), "Wrong list: " + list);
			Helper.check(list.get("wrong").getAsInt() > 0, "Nothing is wrong according to the list");
			save(output.resolve("materials.json"), list.toString().getBytes());

			for (JsonElement row : list.getAsJsonArray("rows")) {
				String id = row.getAsJsonObject().get("id").getAsString();
				HttpResponse<byte[]> icon = get(context, page.resolve("/icon/" + id));
				Helper.check(icon.statusCode() == 200 && icon.body().length > 100, "No icon for " + id);
				save(output.resolve("icon").resolve(id.replace(':', '_') + ".png"), icon.body());
			}

			Helper.check(get(context, page).statusCode() == 200, "The page doesn't load");
			Helper.check(get(context, page.resolve("/icon/nonsense")).statusCode() == 404, "Nonsense should not be found");
			Helper.check(askAs("evil.example", page.getPort()).contains(" 403 "), "Another website can read the list");
			switchOff(context, page);
		}
	}

	/** Off means off: nothing listens, and neither the menu nor the key starts it again. */
	private void switchOff(ClientGameTestContext context, URI page) {
		context.getInput().resizeWindow(1280, 720);
		context.setScreen(() -> new LiteminiScreen(LiteminiScreen.Tab.MATERIALS));
		context.waitTicks(3);
		Helper.check(Menu.shows(context, "Open in browser"), "No button for the browser");
		Menu.click(context, "Settings");
		Menu.click(context, "Material list in browser");
		Helper.check(!Litemini.get().config().browserPage(), "The switch did nothing");
		Helper.check(!answers(page.getPort()), "The page still answers");
		context.takeScreenshot("browser-off-settings");
		Menu.click(context, "Materials");
		Helper.check(!Menu.shows(context, "Open in browser"), "There is still a button for the browser");
		context.takeScreenshot("browser-off-materials");
		context.runOnClient(minecraft -> Litemini.get().openMaterialsInBrowser());
		context.waitTicks(2);
		Helper.check(!answers(page.getPort()), "The key started the page again");

		Menu.click(context, "Settings");
		Menu.click(context, "Material list in browser");
		Helper.check(open(context).equals(page), "Back on, the page has another address");
		Helper.check(!materials(context, page).isEmpty(), "Back on, the list is empty");
		context.setScreen(() -> null);
	}

	private static boolean answers(int port) {
		try (Socket socket = new Socket("127.0.0.1", port)) {
			return socket.isConnected();
		} catch (IOException e) {
			return false;
		}
	}

	/** The answer to a request for the page under another name. */
	private static String askAs(String host, int port) {
		try (Socket socket = new Socket("127.0.0.1", port)) {
			socket.getOutputStream().write(("GET /materials HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n").getBytes());
			return new String(socket.getInputStream().readAllBytes());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static URI open(ClientGameTestContext context) {
		try {
			return context.computeOnClient(minecraft -> Litemini.get().browserPage().open());
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private JsonObject materials(ClientGameTestContext context, URI page) {
		return JsonParser.parseString(new String(get(context, page.resolve("/materials")).body())).getAsJsonObject();
	}

	private HttpResponse<byte[]> get(ClientGameTestContext context, URI uri) {
		return Helper.await(context, client.sendAsync(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofByteArray()));
	}

	private static void save(Path file, byte[] content) {
		try {
			Files.createDirectories(file.getParent());
			Files.write(file, content);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
