package utilsfabric;

import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.arguments.StringArgument.getString;
import static net.minecraft.commands.arguments.StringArgument.greedyString;
import static utilsfabric.UtilsFabric.fail;
import static utilsfabric.UtilsFabric.ok;

/** /tpaignore [ник] — не получать запросы телепорта от игрока, повторно — снова получать. Хранится в world/utils-fabric-ignore.json. */
class Ignore {
	/** кто -> от кого не принимает: id и ник */
	private static Map<UUID, Map<UUID, String>> ignored = new HashMap<>();
	private static Path file;

	static void load(Path from) {
		file = from;
		ignored = Store.load(file, new TypeToken<HashMap<UUID, Map<UUID, String>>>() {}, new HashMap<>());
	}

	static Map<UUID, String> of(UUID who) { return ignored.getOrDefault(who, Map.of()); }

	/** name == null — снова принимать. Сначала диск, потом память. */
	static void set(UUID who, UUID from, String name) {
		Map<UUID, Map<UUID, String>> all = new HashMap<>(ignored);
		Map<UUID, String> mine = new LinkedHashMap<>(of(who));
		if (name == null) mine.remove(from);
		else mine.put(from, name);
		if (mine.isEmpty()) all.remove(who);
		else all.put(who, mine);
		Store.save(file, all);
		ignored = all;
	}

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(UtilsFabric.command("tpaignore", () -> Config.CONFIG.tpa).executes(c -> {
			var mine = of(c.getSource().getPlayerOrException().getUUID()).values();
			return ok(c.getSource(), mine.isEmpty() ? "Вы принимаете запросы от всех" : "Вы не принимаете запросы от: " + String.join(", ", mine));
		}).then(argument("player", greedyString()).suggests(UtilsFabric.suggest((s, p) -> {
			var names = new TreeSet<>(List.of(s.getPlayerNames()));
			if (p != null) names.addAll(of(p.getUUID()).values());
			return names;
		})).executes(c -> toggle(c.getSource(), getString(c, "player").trim()))));
	}

	private static int toggle(CommandSourceStack src, String nick) throws CommandSyntaxException {
		UUID me = src.getPlayerOrException().getUUID();
		MinecraftServer server = src.getServer();
		UUID known = of(me).entrySet().stream().filter(e -> e.getValue().equalsIgnoreCase(nick)).map(Map.Entry::getKey).findFirst().orElse(null);
		UUID id = known != null ? known : Players.id(server, nick);
		if (id == null) return fail(src, "Такого игрока ещё не было");
		if (id.equals(me)) return fail(src, "Это вы");
		String name = Players.name(server, id);
		if (of(me).containsKey(id)) return UtilsFabric.save(src, () -> set(me, id, null)) ? ok(src, "Вы снова принимаете запросы от " + name) : 0;
		if (!UtilsFabric.save(src, () -> set(me, id, name))) return 0;
		Tpa.take(me, id, 0); // уже пришедший запрос тоже не нужен
		return ok(src, "Вы больше не принимаете запросы от " + name + ". Вернуть: /tpaignore " + name);
	}
}
