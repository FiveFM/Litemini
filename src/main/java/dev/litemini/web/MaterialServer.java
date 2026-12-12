package dev.litemini.web;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

import dev.litemini.Config;
import dev.litemini.Litemini;
import dev.litemini.material.MaterialList;
import dev.litemini.material.MaterialTracker;

/** Shows the material list in a browser. Only this computer can reach it, and it starts the first time it is asked for. */
public final class MaterialServer {
	private record CachedJson(@Nullable MaterialList list, long iconVersion, byte[] bytes) {
	}

	private final Config config;
	private final MaterialTracker materials;
	private final ItemIcons icons = new ItemIcons();
	private @Nullable HttpServer server;
	/** Kept apart from the server, so requests that are still running when it stops can read it. */
	private volatile int port;
	private volatile byte @Nullable [] pageBytes;
	private volatile @Nullable CachedJson cachedJson;

	public MaterialServer(Config config, MaterialTracker materials) {
		this.config = config;
		this.materials = materials;
	}

	/** The address of the page, starting the server if needed. */
	public URI open() throws IOException {
		if (!config.browserPage()) {
			throw new IllegalStateException("The browser page is switched off");
		}

		if (server == null) {
			server = listen(config.browserPort());
			server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
			port = server.getAddress().getPort();
			server.createContext("/", this::handle);
			server.start();

			if (config.browserPort() != port) {
				config.setBrowserPort(port);
			}
		}

		return URI.create("http://127.0.0.1:" + port + "/");
	}

	/** The game can't close while the server runs. */
	public void close() {
		if (server != null) {
			server.stop(0);
			server = null;
			cachedJson = null;
			icons.clear();
		}
	}

	/** After switching resource packs, items may look different. */
	public void forgetIcons() {
		icons.clear();
	}

	private static HttpServer listen(int preferredPort) throws IOException {
		InetAddress thisComputer = InetAddress.getByAddress(new byte[] {127, 0, 0, 1});

		if (preferredPort != 0) {
			try {
				return HttpServer.create(new InetSocketAddress(thisComputer, preferredPort), 0);
			} catch (IOException e) {
				Litemini.LOGGER.info("Port {} is taken, picking another one for the material list", preferredPort);
			}
		}

		return HttpServer.create(new InetSocketAddress(thisComputer, 0), 0);
	}

	private void handle(HttpExchange exchange) throws IOException {
		try (exchange) {
			String path = exchange.getRequestURI().getPath();

			if (!isForUs(exchange)) {
				send(exchange, 403, "text/plain", "Forbidden".getBytes(StandardCharsets.UTF_8));
			} else if (path.equals("/")) {
				sendPage(exchange);
			} else if (path.equals("/materials")) {
				exchange.getResponseHeaders().set("Cache-Control", "no-store");
				send(exchange, 200, "application/json", materialsJson());
			} else if (path.startsWith("/icon/")) {
				sendIcon(exchange, path.substring("/icon/".length()));
			} else {
				send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
			}
		}
	}

	/** Turns away other websites that point their own name at this computer to read along. */
	private boolean isForUs(HttpExchange exchange) {
		String host = exchange.getRequestHeaders().getFirst("Host");
		return exchange.getRequestMethod().equals("GET") && (("127.0.0.1:" + port).equals(host) || ("localhost:" + port).equals(host));
	}

	private byte[] materialsJson() {
		MaterialList list = materials.list();
		long iconVersion = icons.version();
		CachedJson cached = cachedJson;

		if (cached == null || cached.list != list || cached.iconVersion != iconVersion) {
			byte[] bytes = toJson(list, iconVersion).toString().getBytes(StandardCharsets.UTF_8);
			cached = new CachedJson(list, iconVersion, bytes);
			cachedJson = cached;
		}

		return cached.bytes;
	}

	private void sendPage(HttpExchange exchange) throws IOException {
		byte[] bytes = pageBytes;

		if (bytes == null) {
			try (InputStream page = MaterialServer.class.getResourceAsStream("/assets/litemini/web/index.html")) {
				bytes = page.readAllBytes();
				pageBytes = bytes;
			}
		}

		send(exchange, 200, "text/html; charset=utf-8", bytes);
	}

	private void sendIcon(HttpExchange exchange, String name) throws IOException {
		Identifier id = Identifier.tryParse(name);
		Item item = id == null ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);

		if (item == null) {
			send(exchange, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
			return;
		}

		try {
			byte[] icon = icons.get(item).get(10, TimeUnit.SECONDS);
			exchange.getResponseHeaders().set("Cache-Control", "max-age=3600");
			send(exchange, 200, "image/png", icon);
		} catch (InterruptedException | ExecutionException | TimeoutException e) {
			Litemini.LOGGER.warn("Could not draw an icon for {}", id, e);
			send(exchange, 500, "text/plain", "Could not draw this item".getBytes(StandardCharsets.UTF_8));
		}
	}

	private static void send(HttpExchange exchange, int status, String type, byte[] body) throws IOException {
		exchange.getResponseHeaders().set("Content-Type", type);
		exchange.sendResponseHeaders(status, body.length);
		exchange.getResponseBody().write(body);
	}

	private static JsonObject toJson(@Nullable MaterialList list, long iconVersion) {
		JsonObject json = new JsonObject();

		if (list != null) {
			JsonArray rows = new JsonArray();

			for (MaterialList.Row row : list.rows()) {
				JsonObject entry = new JsonObject();
				entry.addProperty("id", BuiltInRegistries.ITEM.getKey(row.item()).toString());
				entry.addProperty("name", row.name());
				entry.addProperty("total", row.total());
				entry.addProperty("placed", row.placed());
				entry.addProperty("have", row.have());
				entry.addProperty("stack", row.item().getDefaultMaxStackSize());
				rows.add(entry);
			}

			json.addProperty("name", list.name());
			json.addProperty("complete", list.complete());
			json.addProperty("wrong", list.wrong());
			json.addProperty("icons", iconVersion);
			json.add("rows", rows);
		}

		return json;
	}
}
