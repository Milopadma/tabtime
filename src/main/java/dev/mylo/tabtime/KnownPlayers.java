package dev.mylo.tabtime;

import com.google.common.collect.ImmutableMultimap;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import com.mojang.authlib.properties.PropertyMap;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Names and skins of everyone who has joined, so offline rows keep the right name and head.
 * The server's own name cache expires after a month, so the mod keeps its own copy.
 */
final class KnownPlayers {
	private static final String TEXTURES = "textures";

	/** What an offline row needs to look like the real player. */
	record Known(String name, Optional<Property> skin) {
		PropertyMap properties() {
			return skin.map(s -> new PropertyMap(ImmutableMultimap.of(TEXTURES, s))).orElse(PropertyMap.EMPTY);
		}
	}

	private final Map<UUID, Known> byId = new HashMap<>();
	private final Path cacheFile = FabricLoader.getInstance().getConfigDir().resolve("tabtime-players.json");

	/** Loads names from the server's files first, then lets the mod's own cache win. */
	void load() {
		byId.clear();
		// these cover anyone who joined before the mod was installed
		readNameList(Path.of("usercache.json"));
		readNameList(Path.of("whitelist.json"));
		readCache();
		TabTime.LOG.info("tab time knows {} players", byId.size());
	}

	Optional<Known> get(UUID id) {
		return Optional.ofNullable(byId.get(id));
	}

	/** Saves a joining player's current name and skin. */
	void remember(GameProfile profile) {
		Optional<Property> skin = profile.properties().get(TEXTURES).stream().findFirst();
		Known known = new Known(profile.name(), skin);
		if (known.equals(byId.get(profile.id()))) {
			return;
		}
		byId.put(profile.id(), known);
		saveCache();
	}

	private void readNameList(Path path) {
		switch (Io.readJson(path)) {
			case Io.Failed<JsonElement>(String reason) -> TabTime.LOG.debug("skipping {}", reason);
			case Io.Ok<JsonElement>(JsonElement json) -> {
				if (!json.isJsonArray()) {
					TabTime.LOG.warn("{} isn't a list, so names from it are skipped", path);
					return;
				}
				for (JsonElement element : json.getAsJsonArray()) {
					Optional<JsonObject> entry = Io.object(element);
					if (entry.isEmpty()) {
						continue;
					}
					Optional<UUID> id = Io.string(entry.get(), "uuid").flatMap(Io::uuid);
					Optional<String> name = Io.string(entry.get(), "name");
					if (id.isEmpty() || name.isEmpty()) {
						continue;
					}
					byId.put(id.get(), new Known(name.get(), Optional.empty()));
				}
			}
		}
	}

	private void readCache() {
		switch (Io.readJson(cacheFile)) {
			case Io.Failed<JsonElement>(String reason) -> TabTime.LOG.debug("no saved players yet ({})", reason);
			case Io.Ok<JsonElement>(JsonElement json) -> {
				Optional<JsonObject> root = Io.object(json);
				if (root.isEmpty()) {
					TabTime.LOG.warn("{} isn't a json object, so saved skins are skipped", cacheFile);
					return;
				}
				for (Map.Entry<String, JsonElement> saved : root.get().entrySet()) {
					Optional<UUID> id = Io.uuid(saved.getKey());
					Optional<JsonObject> entry = Io.object(saved.getValue());
					if (id.isEmpty() || entry.isEmpty()) {
						continue;
					}
					Optional<String> name = Io.string(entry.get(), "name");
					if (name.isEmpty()) {
						continue;
					}
					Optional<Property> skin = Io.string(entry.get(), "skin")
							.map(value -> new Property(TEXTURES, value, Io.string(entry.get(), "skinSignature").orElse(null)));
					byId.put(id.get(), new Known(name.get(), skin));
				}
			}
		}
	}

	private void saveCache() {
		JsonObject root = new JsonObject();
		byId.forEach((id, known) -> {
			JsonObject entry = new JsonObject();
			entry.addProperty("name", known.name());
			known.skin().ifPresent(skin -> {
				entry.addProperty("skin", skin.value());
				if (skin.signature() != null) {
					entry.addProperty("skinSignature", skin.signature());
				}
			});
			root.add(id.toString(), entry);
		});
		String text = new GsonBuilder().setPrettyPrinting().create().toJson(root);
		if (Io.writeString(cacheFile, text) instanceof Io.Failed<Path>(String reason)) {
			TabTime.LOG.warn("couldn't save player names and skins, offline rows may show old ones: {}", reason);
		}
	}
}
