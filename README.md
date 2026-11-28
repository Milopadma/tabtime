<img src="assets/icon.png" width="96" alt="">

# Tab Time

Tab Time is a server-side Fabric mod that shows every player's total playtime in the tab list, including players who are offline.

- Online players show their time next to their name, like `Steve · 4h 12m`, and it updates every 15 seconds.
- Players who have joined before but are offline are listed underneath in grey, like `Alex · offline · 1d 3h`.

Players don't need to install anything, because the mod only runs on the server.

![The tab list with an online player and an offline player](assets/tab-list.png)

## Requirements

- Minecraft 26.3
- Fabric Loader 0.20.1 or newer
- [Fabric API](https://modrinth.com/mod/fabric-api)

## How it works

Playtime comes from Minecraft's own play time statistic, so it includes time played before the mod was installed. Offline players are everyone with a stats file in the world.

When a player joins, the mod saves their name and skin to `config/tabtime-players.json` so their offline row keeps the right name and head. Players who joined before the mod was installed show a default skin until they join again.

## Building

You need Java 25. Run:

```sh
./gradlew build
```

The jar is written to `build/libs/`.
