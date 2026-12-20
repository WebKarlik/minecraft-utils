package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

import static net.minecraft.commands.Commands.argument;
import static net.minecraft.commands.Commands.literal;
import static net.minecraft.commands.arguments.EntityArgument.getPlayer;
import static net.minecraft.commands.arguments.EntityArgument.player;

/** /tpa ник, /tpaccept [ник], /tpdeny [ник]. Без ника — последний запрос. */
class Tpa {
	static final long EXPIRE_NS = 60_000_000_000L;
	/** кому -> (от кого -> когда), новые в конце */
	static final Map<UUID, LinkedHashMap<UUID, Long>> REQUESTS = new HashMap<>();

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(literal("tpa").then(argument("player", player())
				.executes(c -> request(c.getSource(), getPlayer(c, "player")))));
		for (boolean accept : new boolean[]{true, false})
			d.register(literal(accept ? "tpaccept" : "tpdeny")
					.executes(c -> answer(c.getSource(), null, accept))
					.then(argument("player", player())
							.executes(c -> answer(c.getSource(), getPlayer(c, "player"), accept))));
	}

	static int request(CommandSourceStack src, ServerPlayer to) throws CommandSyntaxException {
		ServerPlayer from = src.getPlayerOrException();
		if (from == to) return UtilsFabric.fail(src, "Нельзя отправить запрос самому себе");
		var requests = REQUESTS.computeIfAbsent(to.getUUID(), u -> new LinkedHashMap<>());
		requests.values().removeIf(Tpa::expired);
		if (requests.containsKey(from.getUUID())) return UtilsFabric.fail(src, "Запрос уже отправлен, ждите ответа");
		requests.put(from.getUUID(), System.nanoTime());
		String name = from.getGameProfile().name();
		to.sendSystemMessage(Component.literal(name + " хочет телепортироваться к вам ")
				.append(button("[Принять]", "/tpaccept " + name, ChatFormatting.GREEN)).append(" ")
				.append(button("[Отклонить]", "/tpdeny " + name, ChatFormatting.RED)));
		return UtilsFabric.ok(src, "Запрос отправлен игроку " + to.getGameProfile().name() + ", действует 60 секунд");
	}

	static int answer(CommandSourceStack src, ServerPlayer who, boolean accept) throws CommandSyntaxException {
		ServerPlayer to = src.getPlayerOrException();
		var requests = REQUESTS.getOrDefault(to.getUUID(), new LinkedHashMap<>());
		requests.values().removeIf(Tpa::expired);
		UUID id = who != null ? who.getUUID() : requests.isEmpty() ? null : requests.lastEntry().getKey();
		if (id == null || requests.remove(id) == null) return UtilsFabric.fail(src, "Нет активных запросов");
		ServerPlayer from = src.getServer().getPlayerList().getPlayer(id);
		if (from == null) return UtilsFabric.fail(src, "Игрок уже вышел");
		String name = to.getGameProfile().name();
		if (!accept) {
			from.sendSystemMessage(Component.literal(name + " отклонил(а) запрос").withStyle(ChatFormatting.RED));
			return UtilsFabric.ok(src, "Запрос отклонён");
		}
		if (!to.isAlive() || !UtilsFabric.teleport(from, to.level(), to.getX(), to.getY(), to.getZ(), to.getYRot(), to.getXRot()))
			return UtilsFabric.fail(src, "Сейчас телепортировать нельзя");
		from.sendSystemMessage(Component.literal("Вы телепортированы к " + name).withStyle(ChatFormatting.GREEN));
		return UtilsFabric.ok(src, "Запрос принят");
	}

	static void forget(UUID id) {
		REQUESTS.remove(id);
		REQUESTS.values().forEach(r -> r.remove(id));
	}

	private static boolean expired(long since) { return System.nanoTime() - since > EXPIRE_NS; }

	private static Component button(String text, String command, ChatFormatting color) {
		return Component.literal(text).withStyle(s -> s.withColor(color).withClickEvent(new ClickEvent.RunCommand(command)));
	}
}
