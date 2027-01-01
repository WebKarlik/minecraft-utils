package utilsfabric;

import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.minecraft.commands.arguments.StringArgument.getString;
import static net.minecraft.commands.arguments.StringArgument.greedyString;
import static net.minecraft.commands.arguments.StringArgument.string;
import static net.minecraft.commands.Commands.argument;
import static utilsfabric.Config.CONFIG;
import static utilsfabric.UtilsFabric.command;
import static utilsfabric.UtilsFabric.fail;
import static utilsfabric.UtilsFabric.ok;
import static utilsfabric.UtilsFabric.save;
import static utilsfabric.UtilsFabric.suggest;

/**
 * /sethome, /home, /delhome [название] и /homes; /sharehome, /unsharehome и /visithome для общих точек.
 * /sethome без названия ставит новую точку. Хранятся по игрокам: world/utils-fabric-homes/uuid.json.
 */
class Homes {
	static final int MAX_NAME = 32;
	static final String DEFAULT = "home";
	private static final String FILE = "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.json(\\.bak)?";
	/** Ссылка на точку игрока owner. */
	record Ref(UUID owner, String name) implements Comparable<Ref> {
		@Override public int compareTo(Ref o) { return owner.equals(o.owner) ? name.compareTo(o.name) : owner.compareTo(o.owner); }
	}
	private static Map<UUID, TreeMap<String, Place>> homes = new HashMap<>();
	/** Кому -> какие чужие точки открыты. Собирается при загрузке, на диск не пишется. */
	private static final Map<UUID, TreeSet<Ref>> OPEN = new HashMap<>();
	private static Path dir;

	static void load(Path world) {
		dir = world.normalize().resolve("utils-fabric-homes");
		migrate(dir.resolveSibling("utils-fabric-homes.json"));
		homes = read(dir);
		OPEN.clear();
		homes.forEach((owner, mine) -> mine.forEach((name, at) -> index(owner, name, null, at)));
	}

	private static Map<UUID, TreeMap<String, Place>> read(Path from) {
		Map<UUID, TreeMap<String, Place>> all = new HashMap<>();
		if (!Files.exists(from)) return all;
		try (Stream<Path> files = Files.list(from)) {
			for (String name : files.map(f -> f.getFileName().toString()).filter(n -> n.matches(FILE)).map(n -> n.substring(0, 36)).collect(Collectors.toSet()))
				all.put(UUID.fromString(name), Store.load(from.resolve(name + ".json"), new TypeToken<>() {}, new TreeMap<>()));
		} catch (IOException e) {
			throw new UncheckedIOException("Не читается " + from, e);
		}
		return all;
	}

	/**
	 * Общий файл прежних версий раскладывается по игрокам. Папка dir появляется переименованием целиком,
	 * поэтому она есть, только если перенос закончен: прерванный начнётся заново, законченный не повторится.
	 */
	private static void migrate(Path old) {
		if (!Files.exists(old)) return;
		Path backup = old.resolveSibling("utils-fabric-homes-backup.json"), part = old.resolveSibling("utils-fabric-homes.part");
		try {
			if (!Files.exists(dir)) {
				Map<UUID, TreeMap<String, Place>> all = Store.load(old, new TypeToken<HashMap<UUID, TreeMap<String, Place>>>() {}, new HashMap<>());
				all.values().removeIf(mine -> mine == null || mine.isEmpty());
				if (Files.exists(backup) && Files.mismatch(old, backup) != -1) // копия от другого переноса
					Files.move(backup, backup.resolveSibling(backup.getFileName() + "." + System.currentTimeMillis()));
				Path tmp = backup.resolveSibling(backup.getFileName() + ".tmp");
				Files.deleteIfExists(tmp);
				Files.copy(old, tmp);
				Store.replace(tmp, backup);
				Files.createDirectories(part);
				try (Stream<Path> rest = Files.list(part)) { for (Path p : rest.toList()) Files.delete(p); }
				all.forEach((id, mine) -> Store.save(part.resolve(id + ".json"), mine));
				if (!read(part).equals(all)) throw new IOException("записанное не совпало с исходным");
				Files.move(part, dir);
				Store.LOG.info("Точки дома перенесены в {}: игроков {}, прежний файл сохранён как {}", dir, all.size(), backup);
			}
			if (Files.exists(backup) && Files.mismatch(old, backup) == -1) Files.delete(old);
			else Store.LOG.warn("{} не используется: точки дома уже хранятся в {}", old, dir);
		} catch (IOException e) {
			throw new UncheckedIOException("Не перенесены точки дома из " + old, e);
		}
	}

	interface Action { int run(CommandSourceStack src, ServerPlayer p, TreeMap<String, Place> mine, String name) throws CommandSyntaxException; }

	private static SuggestionProvider<CommandSourceStack> mine() { return suggest((s, p) -> p == null ? List.of() : of(p).keySet()); }

	static void register(CommandDispatcher<CommandSourceStack> d) {
		add(d, "sethome", false, (src, p, mine, typed) -> {
			String name = typed;
			for (int i = 1; name.isEmpty(); i++) { // home, home2, home3...
				String free = i == 1 ? DEFAULT : DEFAULT + i;
				if (!mine.containsKey(free)) name = free;
			}
			if (name.length() > MAX_NAME) return fail(src, "Название длиннее " + MAX_NAME + " символов");
			if (!mine.containsKey(name) && mine.size() >= CONFIG.maxHomes)
				return fail(src, "Можно не больше " + CONFIG.maxHomes + " точек, удалите лишнюю: /delhome");
			Place old = mine.get(name), h = old == null ? Place.of(p) : Place.of(p).with(old.icon(), old.shared());
			String to = name;
			if (!save(src, () -> put(p.getUUID(), to, h))) return 0;
			Xaero.share(p, name, h);
			return ok(src, "Точка «" + name + "» сохранена, вернуться: /home " + name
					+ (h.guests().isEmpty() ? "" : ". Она открыта: " + String.join(", ", h.guests().values())));
		});
		add(d, "home", true, (src, p, mine, name) -> {
			if (mine.get(name) == null) return fail(src, "Нет точки «" + name + "». Список: /homes");
			return Teleports.start(p, () -> of(p).get(name), "Вы телепортированы на точку «" + name + "»");
		});
		add(d, "delhome", true, (src, p, mine, name) -> {
			if (!mine.containsKey(name)) return fail(src, "Нет точки «" + name + "». Список: /homes");
			return save(src, () -> put(p.getUUID(), name, null)) ? ok(src, "Точка «" + name + "» удалена") : 0;
		});
		d.register(command("homes", () -> CONFIG.homes).executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			if (CONFIG.menu) return TeleportMenu.openHomes(p);
			String text = of(p).isEmpty() ? "Точек нет, поставьте: /sethome"
					: "Ваши точки (" + of(p).size() + "/" + CONFIG.maxHomes + "): " + String.join(", ", of(p).keySet());
			for (Ref r : openTo(p.getUUID())) text += "\nОткрыта вам: /visithome " + nick(c.getSource().getServer(), r) + " " + r.name;
			return ok(c.getSource(), text);
		}));
		// название в конце и целиком: в нём бывают пробелы, а подкоманда /home спорила бы с названием точки
		for (boolean open : new boolean[]{true, false})
			d.register(command(open ? "sharehome" : "unsharehome", () -> CONFIG.homes).then(argument("player", string())
					.suggests(suggest((s, p) -> open ? Stream.of(s.getPlayerNames()).map(StringArgumentType::escapeIfRequired).toList() : p == null ? List.of()
							: of(p).values().stream().flatMap(at -> at.guests().values().stream()).distinct().map(StringArgumentType::escapeIfRequired).toList()))
					.executes(c -> share(c, DEFAULT, open))
					.then(argument("name", greedyString()).suggests(mine()).executes(c -> share(c, getString(c, "name").trim(), open)))));
		d.register(command("visithome", () -> CONFIG.homes).then(argument("player", string())
				.suggests(suggest((s, p) -> p == null ? List.of() : openTo(p.getUUID()).stream().map(r -> nick(s, r)).distinct().toList()))
				.executes(c -> visit(c, DEFAULT))
				.then(argument("name", greedyString())
						.suggests(suggest((s, p, c) -> p == null ? List.of() : openTo(p.getUUID()).stream().filter(r -> owns(s, r, getString(c, "player"))).map(Ref::name).toList()))
						.executes(c -> visit(c, getString(c, "name").trim())))));
	}

	private static void add(CommandDispatcher<CommandSourceStack> d, String command, boolean existing, Action action) {
		var name = argument("name", greedyString()).executes(c -> run(c, getString(c, "name").trim(), existing, action));
		if (existing) name.suggests(mine());
		d.register(command(command, () -> CONFIG.homes).executes(c -> run(c, "", existing, action)).then(name));
	}

	private static int run(CommandContext<CommandSourceStack> c, String name, boolean existing, Action action) throws CommandSyntaxException {
		ServerPlayer p = c.getSource().getPlayerOrException();
		return action.run(c.getSource(), p, of(p), UtilsFabric.match(of(p).keySet(), name.isEmpty() && existing ? DEFAULT : name));
	}

	/** /sharehome и /unsharehome. Закрыть можно и тому, кто не на сервере. */
	private static int share(CommandContext<CommandSourceStack> c, String typed, boolean open) throws CommandSyntaxException {
		CommandSourceStack src = c.getSource();
		ServerPlayer p = src.getPlayerOrException();
		String nick = getString(c, "player"), name = UtilsFabric.match(of(p).keySet(), typed);
		Place at = of(p).get(name);
		if (at == null) return fail(src, "Нет точки «" + name + "». Список: /homes");
		ServerPlayer guest = src.getServer().getPlayerList().getPlayerByName(nick);
		boolean has = guest != null && at.guests().containsKey(guest.getUUID());
		if (!open) {
			UUID id = has ? guest.getUUID() : at.guests().entrySet().stream().filter(e -> e.getValue().equalsIgnoreCase(nick)).map(Map.Entry::getKey).findFirst().orElse(null);
			if (id == null) return fail(src, "Точка «" + name + "» не открыта игроку " + nick);
			return save(src, () -> share(p.getUUID(), name, id, null)) ? ok(src, "Точка «" + name + "» закрыта для игрока " + nick) : 0;
		}
		if (guest == null) return fail(src, "Игрока " + nick + " нет на сервере");
		if (guest == p) return fail(src, "Это ваша точка");
		if (has) return fail(src, "Точка «" + name + "» уже открыта игроку " + nick);
		if (!save(src, () -> share(p.getUUID(), name, guest.getUUID(), guest.getGameProfile().name()))) return 0;
		announce(p, name, guest);
		return ok(src, "Точка «" + name + "» открыта игроку " + guest.getGameProfile().name());
	}

	static void announce(ServerPlayer owner, String name, ServerPlayer guest) {
		guest.sendSystemMessage(Component.literal(owner.getGameProfile().name() + " открыл(а) вам точку дома «" + name + "»: /homes").withStyle(ChatFormatting.GREEN));
	}

	/** /visithome: доступ проверяется ещё раз в момент телепорта. */
	private static int visit(CommandContext<CommandSourceStack> c, String typed) throws CommandSyntaxException {
		ServerPlayer p = c.getSource().getPlayerOrException();
		String nick = getString(c, "player");
		List<Ref> open = openTo(p.getUUID()).stream().filter(r -> owns(c.getSource().getServer(), r, nick)).toList();
		String name = UtilsFabric.match(open.stream().map(Ref::name).toList(), typed);
		Ref ref = open.stream().filter(r -> r.name.equals(name)).findFirst().orElse(null);
		if (ref == null) return fail(c.getSource(), "Игрок " + nick + " не открывал вам точку «" + name + "». Список: /homes");
		return Teleports.start(p, () -> shared(ref.owner, name, p.getUUID()), "Вы телепортированы на точку «" + name + "» игрока " + nick);
	}

	/** Ник хозяина в том виде, в каком его примет команда. */
	private static String nick(MinecraftServer s, Ref r) { return StringArgumentType.escapeIfRequired(Players.name(s, r.owner)); }

	private static boolean owns(MinecraftServer s, Ref r, String nick) { return Players.name(s, r.owner).equalsIgnoreCase(nick); }

	/** Чужие точки, открытые игроку. */
	static Collection<Ref> openTo(UUID guest) { return Collections.unmodifiableCollection(OPEN.getOrDefault(guest, new TreeSet<>())); }

	/** Точка owner, если она есть и открыта игроку guest. */
	static Place shared(UUID owner, String name, UUID guest) {
		Place at = of(owner).get(name);
		return at != null && at.guests().containsKey(guest) ? at : null;
	}

	/** Открыть точку игроку или закрыть (guestName == null). */
	static void share(UUID owner, String name, UUID guest, String guestName) {
		Place at = of(owner).get(name);
		if (at == null) return; // точку уже удалили
		Map<UUID, String> guests = new LinkedHashMap<>(at.guests());
		if (guestName == null) guests.remove(guest);
		else guests.put(guest, guestName);
		put(owner, name, at.with(at.icon(), guests.isEmpty() ? null : guests));
	}

	/** Записать точку, at == null — удалить. Сначала диск, потом память: при ошибке всё остаётся как было. */
	static void put(UUID owner, String name, Place at) {
		TreeMap<String, Place> mine = new TreeMap<>(of(owner));
		Place old = at == null ? mine.remove(name) : mine.put(name, at);
		Store.save(dir.resolve(owner + ".json"), mine);
		homes.put(owner, mine);
		index(owner, name, old, at);
	}

	private static void index(UUID owner, String name, Place old, Place now) {
		Ref ref = new Ref(owner, name);
		if (old != null) for (UUID guest : old.guests().keySet()) OPEN.computeIfPresent(guest, (g, refs) -> refs.remove(ref) && refs.isEmpty() ? null : refs);
		if (now != null) for (UUID guest : now.guests().keySet()) OPEN.computeIfAbsent(guest, g -> new TreeSet<>()).add(ref);
	}

	/** Точки игрока; менять только через put. */
	static TreeMap<String, Place> of(UUID owner) { return homes.getOrDefault(owner, new TreeMap<>()); }

	static TreeMap<String, Place> of(ServerPlayer p) { return of(p.getUUID()); }
}
