package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.List;
import java.util.Set;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;
import static net.minecraft.commands.arguments.IntegerArgument.getInteger;
import static net.minecraft.commands.arguments.IntegerArgument.integer;

/** /restart [секунд] останавливает сервер с отсчётом в чате; запускает его снова systemd или скрипт. */
class Restart {
	private static final Set<Integer> ANNOUNCE = Set.of(600, 300, 120, 60, 30, 15, 10, 5, 4, 3, 2, 1);
	private static int left = -1;

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(literal("restart").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS))
				.executes(c -> start(c.getSource(), 30))
				.then(literal("cancel").executes(c -> {
					if (left < 0) return UtilsFabric.fail(c.getSource(), "Перезапуск не запланирован");
					left = -1;
					say(c.getSource().getServer(), "Перезапуск отменён", ChatFormatting.GREEN);
					return 1;
				}))
				.then(argument("seconds", integer(1, 3600)).executes(c -> start(c.getSource(), getInteger(c, "seconds")))));
	}

	private static int start(CommandSourceStack src, int seconds) {
		if (src.getServer().getPlayerCount() == 0) {
			UtilsFabric.ok(src, "Игроков нет, перезапускаю сразу");
			src.getServer().halt(false); // пустой сервер засыпает, отсчёт бы не дошёл до конца
			return 1;
		}
		left = seconds;
		say(src.getServer(), "Перезапуск сервера через " + seconds + " с", ChatFormatting.RED);
		return 1;
	}

	/** Сервер остановлен. */
	static void clear() { left = -1; }

	/** Раз в секунду. */
	static void tick(MinecraftServer server) {
		if (left < 0) return;
		if (--left > 0 && server.getPlayerCount() > 0) {
			if (ANNOUNCE.contains(left)) say(server, "Перезапуск через " + left + " с", ChatFormatting.RED);
			return;
		}
		left = -1;
		for (var p : List.copyOf(server.getPlayerList().getPlayers()))
			p.connection.disconnect(Component.literal("Сервер перезапускается, зайдите через минуту"));
		server.halt(false);
	}

	private static void say(MinecraftServer server, String text, ChatFormatting color) {
		server.getPlayerList().broadcastSystemMessage(Component.literal(text).withStyle(color), false);
	}
}
