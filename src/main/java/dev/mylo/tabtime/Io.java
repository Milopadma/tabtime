package dev.mylo.tabtime;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * File and json helpers that hand failures back as values. Java's file api can only report a
 * failure by throwing, so this is the one place the mod catches anything.
 */
final class Io {
	private static final Pattern UUID_PATTERN =
			Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private Io() {}

	/** Either the value that was read or why it couldn't be. */
	sealed interface Result<T> permits Ok, Failed {}

	record Ok<T>(T value) implements Result<T> {}

	record Failed<T>(String reason) implements Result<T> {}

	static Result<JsonElement> readJson(Path path) {
		try {
			return new Ok<>(JsonParser.parseString(Files.readString(path)));
		} catch (IOException | JsonParseException e) {
			return new Failed<>(path + ": " + e.getMessage());
		}
	}

	/** Lists the json files in a folder, treating a folder that doesn't exist yet as empty. */
	static Result<List<Path>> listJson(Path dir) {
		if (!Files.isDirectory(dir)) {
			return new Ok<>(List.of());
		}
		try (Stream<Path> files = Files.list(dir)) {
			return new Ok<>(files.filter(p -> p.getFileName().toString().endsWith(".json")).toList());
		} catch (IOException e) {
			return new Failed<>(dir + ": " + e.getMessage());
		}
	}

	/** Writes through a temp file so a crash mid-write never leaves a half-written file behind. */
	static Result<Path> writeString(Path path, String text) {
		Path temp = path.resolveSibling(path.getFileName() + ".tmp");
		try {
			Files.writeString(temp, text);
			Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			return new Ok<>(path);
		} catch (IOException e) {
			return new Failed<>(path + ": " + e.getMessage());
		}
	}

	static Optional<JsonObject> object(JsonElement element) {
		if (element == null || !element.isJsonObject()) {
			return Optional.empty();
		}
		return Optional.of(element.getAsJsonObject());
	}

	static Optional<String> string(JsonObject object, String key) {
		JsonElement element = object.get(key);
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()) {
			return Optional.empty();
		}
		return Optional.of(element.getAsString());
	}

	static Optional<Integer> integer(JsonObject object, String key) {
		JsonElement element = object.get(key);
		if (element == null || !element.isJsonPrimitive() || !element.getAsJsonPrimitive().isNumber()) {
			return Optional.empty();
		}
		return Optional.of(element.getAsInt());
	}

	static Optional<UUID> uuid(String text) {
		if (!UUID_PATTERN.matcher(text).matches()) {
			return Optional.empty();
		}
		return Optional.of(UUID.fromString(text));
	}
}
