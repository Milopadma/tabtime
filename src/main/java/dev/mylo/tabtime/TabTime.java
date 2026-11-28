package dev.mylo.tabtime;

import com.google.gson.JsonElement;
import com.mojang.authlib.GameProfile;
import dev.mylo.tabtime.mixin.PlayerInfoUpdatePacketAccessor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.stats.Stats;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Shows each player's total playtime in the tab list. Online players get their time next to their
 * name, and everyone who has joined before but is offline gets a greyed-out row underneath.
 */
public final class TabTime implements ModInitializer {
	static final Logger LOG = LoggerFactory.getLogger("tabtime");

	/** How often the times of online players are resent, in ticks (15 seconds). */
	private static final int REFRESH_TICKS = 20 * 15;
	/** Online players sit at the default order of 0, so offline rows sort below them. */
	private static final int OFFLINE_LIST_ORDER = -1;
	/** A negative latency shows the "no connection" icon instead of signal bars. */
	private static final int OFFLINE_LATENCY = -1;
	private static final String SEPARATOR = " · ";
	private static final EnumSet<Action> OFFLINE_ROW_ACTIONS = EnumSet.of(
			Action.ADD_PLAYER,
			Action.UPDATE_LISTED,
			Action.UPDATE_LATENCY,
			Action.UPDATE_GAME_MODE,
			Action.UPDATE_DISPLAY_NAME,
			Action.UPDATE_LIST_ORDER,
			Action.UPDATE_HAT);

	private static final KnownPlayers KNOWN = new KnownPlayers();
	/** Last playtime seen while each player was online, in case their stats file hasn't been saved yet. */
	private static final Map<UUID, Integer> LAST_SEEN_TICKS = new HashMap<>();
	private static Set<UUID> shownRowIds = Set.of();
	private static boolean offlineRowsChanged = true;

	@Override
	public void onInitialize() {
		// naming these classes loads them now, so a broken mixin fails at boot instead of at someone's first join
		LOG.info("tab time hooked into {} and {}",
				ServerPlayer.class.getSimpleName(), ClientboundPlayerInfoUpdatePacket.class.getSimpleName());

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			KNOWN.load();
			offlineRowsChanged = true;
		});
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			KNOWN.remember(handler.getPlayer().getGameProfile());
			offlineRowsChanged = true;
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			ServerPlayer player = handler.getPlayer();
			LAST_SEEN_TICKS.put(player.getUUID(), playTicks(player));
			offlineRowsChanged = true;
		});
		ServerTickEvents.END_SERVER_TICK.register(TabTime::tick);
	}

	/** The tab list name for an online player, used by the {@code ServerPlayer} mixin. */
	public static Component onlineRow(ServerPlayer player) {
		return Component.literal(player.getGameProfile().name())
				.append(Component.literal(SEPARATOR + duration(playTicks(player))).withStyle(ChatFormatting.GRAY));
	}

	private static Component offlineRow(String name, int ticks) {
		return Component.literal(name + SEPARATOR + "offline" + SEPARATOR + duration(ticks)).withStyle(ChatFormatting.GRAY);
	}

	/** Formats ticks as "12m" under an hour, "4h 12m" under a day and "1d 3h" from then on. */
	static String duration(int ticks) {
		long minutes = ticks / 20L / 60L;
		long hours = minutes / 60L;
		long days = hours / 24L;
		if (days > 0) {
			return days + "d " + (hours % 24L) + "h";
		}
		if (hours > 0) {
			return hours + "h " + (minutes % 60L) + "m";
		}
		return minutes + "m";
	}

	private static int playTicks(ServerPlayer player) {
		return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
	}

	private static void tick(MinecraftServer server) {
		if (offlineRowsChanged) {
			offlineRowsChanged = false;
			showOfflineRows(server);
		}
		if (server.getTickCount() % REFRESH_TICKS != 0) {
			return;
		}
		List<ServerPlayer> players = server.getPlayerList().getPlayers();
		if (players.isEmpty()) {
			return;
		}
		// vanilla asks each player for their tab list name, which the mixin swaps for the row with playtime
		server.getPlayerList().broadcastAll(
				new ClientboundPlayerInfoUpdatePacket(EnumSet.of(Action.UPDATE_DISPLAY_NAME), players));
	}

	/**
	 * Rebuilds the offline rows and sends them to everyone online. The client ignores an add for a row
	 * it already has, so sending the full set again is safe.
	 */
	private static void showOfflineRows(MinecraftServer server) {
		PlayerList playerList = server.getPlayerList();
		Set<UUID> online = new HashSet<>();
		for (ServerPlayer player : playerList.getPlayers()) {
			online.add(player.getUUID());
			LAST_SEEN_TICKS.put(player.getUUID(), playTicks(player));
		}

		Path statsDir = server.getWorldPath(LevelResource.PLAYER_STATS_DIR);
		switch (Io.listJson(statsDir)) {
			case Io.Failed<List<Path>>(String reason) ->
					LOG.warn("couldn't list player stats, so offline players stay hidden: {}", reason);
			case Io.Ok<List<Path>>(List<Path> files) -> {
				List<ClientboundPlayerInfoUpdatePacket.Entry> rows = new ArrayList<>();
				for (Path file : files) {
					offlineEntry(file, online).ifPresent(rows::add);
				}
				replaceRows(playerList, rows);
			}
		}
	}

	private static Optional<ClientboundPlayerInfoUpdatePacket.Entry> offlineEntry(Path statsFile, Set<UUID> online) {
		String fileName = statsFile.getFileName().toString();
		Optional<UUID> id = Io.uuid(fileName.substring(0, fileName.length() - ".json".length()));
		if (id.isEmpty() || online.contains(id.get())) {
			return Optional.empty();
		}
		Optional<KnownPlayers.Known> saved = KNOWN.get(id.get());
		if (saved.isEmpty()) {
			LOG.warn("no name saved for player {}, so they're left out of the tab list until they rejoin", id.get());
			return Optional.empty();
		}
		KnownPlayers.Known known = saved.get();

		int ticks = Math.max(LAST_SEEN_TICKS.getOrDefault(id.get(), 0), savedPlayTicks(statsFile));
		// a separate id keeps this row from clashing with the real player's row when they come back
		UUID rowId = UUID.nameUUIDFromBytes(("tabtime:offline:" + id.get()).getBytes(StandardCharsets.UTF_8));
		GameProfile profile = new GameProfile(rowId, known.name(), known.properties());
		return Optional.of(new ClientboundPlayerInfoUpdatePacket.Entry(
				rowId, profile, true, OFFLINE_LATENCY, GameType.SURVIVAL,
				offlineRow(known.name(), ticks), true, OFFLINE_LIST_ORDER, null));
	}

	private static int savedPlayTicks(Path statsFile) {
		return switch (Io.readJson(statsFile)) {
			case Io.Failed<JsonElement>(String reason) -> {
				LOG.warn("couldn't read playtime, showing the last time seen instead: {}", reason);
				yield 0;
			}
			case Io.Ok<JsonElement>(JsonElement json) -> Io.object(json)
					.flatMap(root -> Io.object(root.get("stats")))
					.flatMap(stats -> Io.object(stats.get("minecraft:custom")))
					.flatMap(custom -> Io.integer(custom, "minecraft:play_time"))
					.orElse(0);
		};
	}

	private static void replaceRows(PlayerList playerList, List<ClientboundPlayerInfoUpdatePacket.Entry> rows) {
		Set<UUID> rowIds = new HashSet<>();
		for (ClientboundPlayerInfoUpdatePacket.Entry row : rows) {
			rowIds.add(row.profileId());
		}
		List<UUID> stale = shownRowIds.stream().filter(id -> !rowIds.contains(id)).toList();
		if (!stale.isEmpty()) {
			playerList.broadcastAll(new ClientboundPlayerInfoRemovePacket(stale));
		}
		if (!rows.isEmpty()) {
			ClientboundPlayerInfoUpdatePacket packet =
					new ClientboundPlayerInfoUpdatePacket(EnumSet.copyOf(OFFLINE_ROW_ACTIONS), List.<ServerPlayer>of());
			((PlayerInfoUpdatePacketAccessor) (Object) packet).tabtime$setEntries(List.copyOf(rows));
			playerList.broadcastAll(packet);
		}
		shownRowIds = rowIds;
	}
}
