package utilsfabric;

import com.google.gson.reflect.TypeToken;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.permission.v1.PermissionPredicates;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionLevel;

import java.nio.file.Path;
import java.util.TreeMap;
import java.util.function.Consumer;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.arguments.StringArgument.getString;
import static net.minecraft.commands.arguments.StringArgument.greedyString;
import static utilsfabric.UtilsFabric.command;
import static utilsfabric.UtilsFabric.fail;
import static utilsfabric.UtilsFabric.ok;

/** Общие точки: /spawn, /warp, /warps и их установка. Хранятся в world/utils-fabric-warps.json. */
class Warps {
	static class Data { Place spawn; TreeMap<String, Place> warps = new TreeMap<>(); }
	static Data data = new Data();
	static Path file;

	static void load(MinecraftServer server) {
		file = UtilsFabric.worldFile(server, "warps");
		data = Store.load(file, TypeToken.get(Data.class), new Data());
	}

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(command("spawn", () -> Config.CONFIG.warps).executes(c -> Teleports.start(c.getSource().getPlayerOrException(),
				() -> data.spawn != null ? data.spawn : worldSpawn(c.getSource().getServer()), "Вы на спавне")));
		d.register(command("warp", () -> Config.CONFIG.warps).then(argument("name", greedyString())
				.suggests(UtilsFabric.suggest((s, p) -> data.warps.keySet())).executes(c -> {
					String name = UtilsFabric.match(data.warps.keySet(), getString(c, "name").trim());
					if (data.warps.get(name) == null) return fail(c.getSource(), "Нет варпа «" + name + "». Список: /warps");
					return Teleports.start(c.getSource().getPlayerOrException(), () -> data.warps.get(name), "Вы на варпе «" + name + "»");
				})));
		d.register(command("warps", () -> Config.CONFIG.warps).executes(c -> {
			if (Config.CONFIG.menu && !data.warps.isEmpty() && c.getSource().getPlayer() != null)
				return Window.open(c.getSource().getPlayer(), "Варпы", TeleportMenu.warps());
			return ok(c.getSource(), data.warps.isEmpty() ? "Варпов пока нет" : "Варпы: " + String.join(", ", data.warps.keySet()));
		}));

		d.register(admin("setspawn").executes(c -> {
			Place at = Place.of(c.getSource().getPlayerOrException());
			return change(c.getSource(), next -> next.spawn = at) ? ok(c.getSource(), "Точка /spawn установлена") : 0;
		}));
		d.register(admin("setwarp").then(argument("name", greedyString()).executes(c -> {
			String name = UtilsFabric.match(data.warps.keySet(), getString(c, "name").trim());
			if (name.isEmpty() || name.length() > Homes.MAX_NAME) return fail(c.getSource(), "Название от 1 до " + Homes.MAX_NAME + " символов");
			Place at = Place.of(c.getSource().getPlayerOrException());
			return change(c.getSource(), next -> next.warps.put(name, at)) ? ok(c.getSource(), "Варп «" + name + "» сохранён") : 0;
		})));
		d.register(admin("delwarp").then(argument("name", greedyString())
				.suggests(UtilsFabric.suggest((s, p) -> data.warps.keySet())).executes(c -> {
					String name = UtilsFabric.match(data.warps.keySet(), getString(c, "name").trim());
					if (!data.warps.containsKey(name)) return fail(c.getSource(), "Нет варпа «" + name + "»");
					return change(c.getSource(), next -> next.warps.remove(name)) ? ok(c.getSource(), "Варп «" + name + "» удалён") : 0;
				})));
	}

	/** Сначала диск, потом память: при ошибке всё остаётся как было. */
	private static boolean change(CommandSourceStack src, Consumer<Data> edit) {
		Data next = new Data();
		next.spawn = data.spawn;
		next.warps.putAll(data.warps);
		edit.accept(next);
		if (!UtilsFabric.save(src, () -> Store.save(file, next))) return false;
		data = next;
		return true;
	}

	private static LiteralArgumentBuilder<CommandSourceStack> admin(String name) {
		return Commands.literal(name).requires(PermissionPredicates.custom(s -> Config.CONFIG.warps
				&& (Config.CONFIG.anyoneCanSetWarps || s.permissionLevel().isEqualOrHigherThan(PermissionLevel.GAMEMASTERS)), false));
	}

	/** Спавн мира, поднятый до места, где игрок не окажется в блоке. */
	private static Place worldSpawn(MinecraftServer server) {
		var spawn = server.getRespawnData();
		ServerLevel level = server.getLevel(spawn.dimension());
		if (level == null) return null;
		BlockPos pos = spawn.pos();
		while (pos.getY() < level.getMaxY() && !(free(level, pos) && free(level, pos.above()))) pos = pos.above();
		return new Place(spawn.dimension().identifier().toString(), pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, spawn.yaw(), spawn.pitch());
	}

	private static boolean free(ServerLevel level, BlockPos pos) {
		return level.getBlockState(pos).getCollisionShape(level, pos).isEmpty();
	}
}
