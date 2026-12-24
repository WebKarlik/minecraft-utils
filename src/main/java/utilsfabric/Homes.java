package utilsfabric;

import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.file.Path;
import java.util.*;

import static net.minecraft.commands.arguments.StringArgument.getString;
import static net.minecraft.commands.arguments.StringArgument.greedyString;
import static net.minecraft.commands.Commands.argument;
import static utilsfabric.Config.CONFIG;

/** /sethome, /home, /delhome [название] и /homes. /sethome без названия ставит новую точку. Хранятся в world/utils-fabric-homes.json. */
class Homes {
	static final int MAX_NAME = 32;
	static final String DEFAULT = "home";
	static Map<UUID, TreeMap<String, Place>> homes = new HashMap<>();
	static Path file;

	static void load(MinecraftServer server) {
		file = UtilsFabric.worldFile(server, "homes");
		homes = Store.load(file, new TypeToken<HashMap<UUID, TreeMap<String, Place>>>() {}, new HashMap<>());
	}

	interface Action { int run(CommandSourceStack src, ServerPlayer p, TreeMap<String, Place> mine, String name) throws CommandSyntaxException; }

	static void register(CommandDispatcher<CommandSourceStack> d) {
		add(d, "sethome", false, (src, p, mine, name) -> {
			for (int i = 1; name.isEmpty(); i++) { // home, home2, home3...
				String free = i == 1 ? DEFAULT : DEFAULT + i;
				if (!mine.containsKey(free)) name = free;
			}
			if (name.length() > MAX_NAME) return UtilsFabric.fail(src, "Название длиннее " + MAX_NAME + " символов");
			if (!mine.containsKey(name) && mine.size() >= CONFIG.maxHomes)
				return UtilsFabric.fail(src, "Можно не больше " + CONFIG.maxHomes + " точек, удалите лишнюю: /delhome");
			Place old = mine.get(name), h = old == null ? Place.of(p) : Place.of(p).with(old.icon(), old.shared());
			mine.put(name, h);
			Store.save(file, homes);
			Xaero.share(p, name, h);
			return UtilsFabric.ok(src, "Точка «" + name + "» сохранена, вернуться: /home " + name
					+ (h.guests().isEmpty() ? "" : ". Она открыта: " + String.join(", ", h.guests().values())));
		});
		add(d, "home", true, (src, p, mine, name) -> {
			Place h = mine.get(name);
			if (h == null) return UtilsFabric.fail(src, "Нет точки «" + name + "». Список: /homes");
			return Teleports.start(p, () -> h, "Вы телепортированы на точку «" + name + "»");
		});
		add(d, "delhome", true, (src, p, mine, name) -> {
			if (mine.remove(name) == null) return UtilsFabric.fail(src, "Нет точки «" + name + "». Список: /homes");
			Store.save(file, homes);
			return UtilsFabric.ok(src, "Точка «" + name + "» удалена");
		});
		d.register(UtilsFabric.command("homes", () -> CONFIG.homes).executes(c -> {
			var mine = of(c.getSource().getPlayerOrException());
			if (CONFIG.menu) return TeleportMenu.openHomes(c.getSource().getPlayer());
			return UtilsFabric.ok(c.getSource(), mine.isEmpty() ? "Точек нет, поставьте: /sethome"
					: "Ваши точки (" + mine.size() + "/" + CONFIG.maxHomes + "): " + String.join(", ", mine.keySet()));
		}));
	}

	private static void add(CommandDispatcher<CommandSourceStack> d, String command, boolean existing, Action action) {
		var name = argument("name", greedyString()).executes(c -> run(c, getString(c, "name").trim(), existing, action));
		if (existing) name.suggests(UtilsFabric.suggest((s, p) -> p == null ? List.of() : homes.getOrDefault(p.getUUID(), new TreeMap<>()).keySet()));
		d.register(UtilsFabric.command(command, () -> CONFIG.homes).executes(c -> run(c, "", existing, action)).then(name));
	}

	private static int run(CommandContext<CommandSourceStack> c, String name, boolean existing, Action action) throws CommandSyntaxException {
		ServerPlayer p = c.getSource().getPlayerOrException();
		return action.run(c.getSource(), p, of(p), name.isEmpty() && existing ? DEFAULT : name);
	}

	/** Точка owner, если она есть и открыта игроку guest. */
	static Place shared(UUID owner, String name, UUID guest) {
		Place at = homes.getOrDefault(owner, new TreeMap<>()).get(name);
		return at != null && at.guests().containsKey(guest) ? at : null;
	}

	/** Открыть точку игроку или закрыть (guestName == null). */
	static void share(UUID owner, String name, UUID guest, String guestName) {
		homes.getOrDefault(owner, new TreeMap<>()).computeIfPresent(name, (n, at) -> {
			Map<UUID, String> guests = new LinkedHashMap<>(at.guests());
			if (guestName == null) guests.remove(guest);
			else guests.put(guest, guestName);
			return at.with(at.icon(), guests.isEmpty() ? null : guests);
		});
		Store.save(file, homes);
	}

	static TreeMap<String, Place> of(ServerPlayer p) {
		return homes.computeIfAbsent(p.getUUID(), u -> new TreeMap<>());
	}
}
