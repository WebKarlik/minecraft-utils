package utilsfabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

import static net.minecraft.commands.arguments.StringArgument.getString;
import static net.minecraft.commands.arguments.StringArgument.greedyString;
import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;

/** /sethome, /home, /delhome [название] и /homes. /sethome без названия ставит новую точку. Хранятся в world/utils-fabric-homes.json. */
class Homes {
	static final int MAX = 5, MAX_NAME = 32;
	static final String DEFAULT = "home";
	static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	record Home(String dim, double x, double y, double z, float yaw, float pitch) {}
	static Map<UUID, TreeMap<String, Home>> homes = new HashMap<>();
	static Path file;

	static void load(MinecraftServer server) {
		file = server.getWorldPath(LevelResource.ROOT).resolve("utils-fabric-homes.json");
		homes = new HashMap<>();
		if (!Files.exists(file)) return;
		try {
			homes = GSON.fromJson(Files.readString(file), new TypeToken<HashMap<UUID, TreeMap<String, Home>>>() {}.getType());
		} catch (Exception e) { // не запускаемся с пустым списком, иначе затрём чужие дома
			throw new IllegalStateException("Повреждён " + file, e);
		}
	}

	static void save() throws IOException {
		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
		Files.writeString(tmp, GSON.toJson(homes));
		Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
	}

	interface Action { int run(CommandSourceStack src, ServerPlayer p, TreeMap<String, Home> mine, String name) throws IOException; }

	static void register(CommandDispatcher<CommandSourceStack> d) {
		add(d, "sethome", false, (src, p, mine, name) -> {
			for (int i = 1; name.isEmpty(); i++) { // home, home2, home3...
				String free = i == 1 ? DEFAULT : DEFAULT + i;
				if (!mine.containsKey(free)) name = free;
			}
			if (name.length() > MAX_NAME) return UtilsFabric.fail(src, "Название длиннее " + MAX_NAME + " символов");
			if (!mine.containsKey(name) && mine.size() >= MAX)
				return UtilsFabric.fail(src, "Можно не больше " + MAX + " точек, удалите лишнюю: /delhome");
			Home h = new Home(p.level().dimension().identifier().toString(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
			mine.put(name, h);
			save();
			Xaero.share(p, name, h);
			return UtilsFabric.ok(src, "Точка «" + name + "» сохранена, вернуться: /home " + name);
		});
		add(d, "home", true, (src, p, mine, name) -> {
			Home h = mine.get(name);
			if (h == null) return UtilsFabric.fail(src, "Нет точки «" + name + "». Список: /homes");
			ServerLevel level = src.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(h.dim)));
			if (level == null || !UtilsFabric.teleport(p, level, h.x, h.y, h.z, h.yaw, h.pitch))
				return UtilsFabric.fail(src, "Сейчас телепортировать нельзя");
			return UtilsFabric.ok(src, "Вы телепортированы на точку «" + name + "»");
		});
		add(d, "delhome", true, (src, p, mine, name) -> {
			if (mine.remove(name) == null) return UtilsFabric.fail(src, "Нет точки «" + name + "». Список: /homes");
			save();
			return UtilsFabric.ok(src, "Точка «" + name + "» удалена");
		});
		d.register(literal("homes").executes(c -> {
			var mine = of(c.getSource().getPlayerOrException());
			return UtilsFabric.ok(c.getSource(), mine.isEmpty() ? "Точек нет, поставьте: /sethome"
					: "Ваши точки (" + mine.size() + "/" + MAX + "): " + String.join(", ", mine.keySet()));
		}));
	}

	private static void add(CommandDispatcher<CommandSourceStack> d, String command, boolean existing, Action action) {
		var name = argument("name", greedyString()).executes(c -> run(c, getString(c, "name").trim(), existing, action));
		ServerOnlyCustomSuggestion names = (server, c, b) -> {
			if (c.getSource().entity() instanceof ServerPlayer p)
				homes.getOrDefault(p.getUUID(), new TreeMap<>()).keySet().stream().filter(n -> n.startsWith(b.getRemaining())).forEach(b::suggest);
			return b.buildFuture();
		};
		if (existing) name.suggests(names.toBrigadier());
		d.register(literal(command).executes(c -> run(c, "", existing, action)).then(name));
	}

	private static int run(CommandContext<CommandSourceStack> c, String name, boolean existing, Action action) throws CommandSyntaxException {
		ServerPlayer p = c.getSource().getPlayerOrException();
		try {
			return action.run(c.getSource(), p, of(p), name.isEmpty() && existing ? DEFAULT : name);
		} catch (IOException e) {
			e.printStackTrace();
			return UtilsFabric.fail(c.getSource(), "Не удалось записать файл с точками");
		}
	}

	static TreeMap<String, Home> of(ServerPlayer p) {
		return homes.computeIfAbsent(p.getUUID(), u -> new TreeMap<>());
	}
}
