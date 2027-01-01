package utilsfabric;

import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.arguments.StringArgument.getString;
import static net.minecraft.commands.arguments.StringArgument.greedyString;
import static utilsfabric.UtilsFabric.fail;
import static utilsfabric.UtilsFabric.ok;

/** /playtime [ник] и /seen ник. Хранится в world/utils-fabric-players.json. */
class Players {
	record Info(String name, long lastSeen, int playTicks) {}
	static Map<UUID, Info> players = new HashMap<>();
	static Path file;

	static void load(MinecraftServer server) {
		file = UtilsFabric.worldFile(server, "players");
		players = Store.load(file, new TypeToken<HashMap<UUID, Info>>() {}, new HashMap<>());
	}

	/** При выходе и раз в 5 минут: после падения сервера данные почти не отстают. */
	static void remember(Collection<ServerPlayer> who) {
		if (who.isEmpty()) return;
		who.forEach(p -> players.put(p.getUUID(), now(p)));
		try {
			Store.save(file, players);
		} catch (UncheckedIOException e) { // диск полон: выход игрока всё равно должен завершиться
			Store.LOG.error("Не сохранено время игроков", e);
		}
	}

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(UtilsFabric.command("playtime", () -> Config.CONFIG.playerInfo).executes(c -> playtime(c.getSource(), now(c.getSource().getPlayerOrException())))
				.then(argument("player", greedyString()).suggests(UtilsFabric.suggest((s, p) -> names(s)))
						.executes(c -> playtime(c.getSource(), find(c.getSource().getServer(), getString(c, "player").trim())))));
		d.register(UtilsFabric.command("seen", () -> Config.CONFIG.playerInfo).then(argument("player", greedyString()).suggests(UtilsFabric.suggest((s, p) -> names(s))).executes(c -> {
			Info i = find(c.getSource().getServer(), getString(c, "player").trim());
			if (i == null) return fail(c.getSource(), "Такого игрока ещё не было");
			if (online(c.getSource().getServer(), i.name) != null) return ok(c.getSource(), i.name + " сейчас на сервере");
			return ok(c.getSource(), i.name + " был(а) " + DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault())
					.format(Instant.ofEpochMilli(i.lastSeen)) + " (" + duration((System.currentTimeMillis() - i.lastSeen) / 1000) + " назад)");
		})));
	}

	private static int playtime(CommandSourceStack src, Info i) {
		return i == null ? fail(src, "Такого игрока ещё не было") : ok(src, i.name + " в игре: " + duration(i.playTicks / 20));
	}

	private static Info now(ServerPlayer p) {
		return new Info(p.getGameProfile().name(), System.currentTimeMillis(), p.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)));
	}

	private static ServerPlayer online(MinecraftServer s, String name) {
		return s.getPlayerList().getPlayers().stream().filter(p -> p.getGameProfile().name().equalsIgnoreCase(name)).findFirst().orElse(null);
	}

	private static Info find(MinecraftServer s, String name) {
		ServerPlayer p = online(s, name);
		return p != null ? now(p) : players.values().stream().filter(i -> i.name.equalsIgnoreCase(name)).findFirst().orElse(null);
	}

	/** null — такого игрока ещё не было. */
	static UUID id(MinecraftServer s, String name) {
		ServerPlayer p = online(s, name);
		return p != null ? p.getUUID() : players.entrySet().stream().filter(e -> e.getValue().name.equalsIgnoreCase(name)).map(Map.Entry::getKey).findFirst().orElse(null);
	}

	static String name(MinecraftServer s, UUID id) {
		ServerPlayer p = s.getPlayerList().getPlayer(id);
		return p != null ? p.getGameProfile().name() : players.containsKey(id) ? players.get(id).name : "неизвестно";
	}

	private static Collection<String> names(MinecraftServer s) {
		var names = new TreeSet<>(List.of(s.getPlayerNames()));
		players.values().forEach(i -> names.add(i.name));
		return names;
	}

	static String duration(long seconds) {
		long m = seconds / 60, h = m / 60, d = h / 24;
		return d > 0 ? d + " д " + h % 24 + " ч" : h > 0 ? h + " ч " + m % 60 + " мин" : m > 0 ? m + " мин" : "меньше минуты";
	}
}
