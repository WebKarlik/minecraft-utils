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
import static net.minecraft.commands.arguments.EntityArgument.getPlayer;
import static net.minecraft.commands.arguments.EntityArgument.player;
import static net.minecraft.commands.arguments.IntegerArgument.getInteger;
import static net.minecraft.commands.arguments.IntegerArgument.integer;
import static utilsfabric.Config.CONFIG;

/** /tpa ник, /tpahere ник, /tpaccept [ник], /tpdeny [ник]. Без ника — последний запрос. */
class Tpa {
	/** here = позвать к себе, а не прийти самому */
	record Request(int id, long time, boolean here) {}
	private static int lastId;
	/** кому -> (от кого -> запрос), новые в конце */
	static final Map<UUID, LinkedHashMap<UUID, Request>> REQUESTS = new HashMap<>();
	/** [кому, от кого] -> когда отклонил: минуту после отказа окно не открываем, чтобы им не донимали */
	private static final Map<List<UUID>, Long> DENIED = new HashMap<>();

	static void register(CommandDispatcher<CommandSourceStack> d) {
		for (boolean here : new boolean[]{false, true})
			d.register(UtilsFabric.command(here ? "tpahere" : "tpa", () -> CONFIG.tpa).executes(c -> menu(c.getSource(), here)).then(argument("player", player())
					.executes(c -> request(c.getSource(), getPlayer(c, "player"), here))));
		for (boolean accept : new boolean[]{true, false})
			d.register(UtilsFabric.command(accept ? "tpaccept" : "tpdeny", () -> CONFIG.tpa)
					.executes(c -> answer(c.getSource(), null, 0, accept))
					.then(argument("player", player())
							.executes(c -> answer(c.getSource(), getPlayer(c, "player"), 0, accept))
							// номер подставляют кнопки: старая кнопка не ответит на новый запрос
							.then(argument("request", integer(1)).executes(c -> answer(c.getSource(), getPlayer(c, "player"), getInteger(c, "request"), accept)))));
	}

	/** Без ника — выбор игрока в меню. */
	private static int menu(CommandSourceStack src, boolean here) throws CommandSyntaxException {
		if (!CONFIG.menu) return UtilsFabric.fail(src, "Укажите ник игрока");
		var players = TeleportMenu.players(src.getPlayerOrException(), here);
		if (players.isEmpty()) return UtilsFabric.fail(src, "Других игроков на сервере нет");
		return Window.open(src.getPlayerOrException(), here ? "Кого позвать к себе" : "К кому телепортироваться", players);
	}

	static int request(CommandSourceStack src, ServerPlayer to, boolean here) throws CommandSyntaxException {
		ServerPlayer from = src.getPlayerOrException();
		if (from == to) return UtilsFabric.fail(src, "Нельзя отправить запрос самому себе");
		var requests = REQUESTS.computeIfAbsent(to.getUUID(), u -> new LinkedHashMap<>());
		requests.values().removeIf(Tpa::expired);
		if (requests.containsKey(from.getUUID())) return UtilsFabric.fail(src, "Запрос уже отправлен, ждите ответа");
		requests.put(from.getUUID(), new Request(++lastId, System.nanoTime(), here));
		String name = from.getGameProfile().name(), key = name + " " + lastId;
		to.sendSystemMessage(Component.literal(name + (here ? " зовёт вас к себе " : " хочет телепортироваться к вам "))
				.append(button("[Принять]", "/tpaccept " + key, ChatFormatting.GREEN)).append(" ")
				.append(button("[Отклонить]", "/tpdeny " + key, ChatFormatting.RED)));
		Long denied = DENIED.get(List.of(to.getUUID(), from.getUUID()));
		if (CONFIG.tpaWindow && free(to) && (denied == null || forgiven(denied)))
			TeleportMenu.request(to, from, here, key);
		return UtilsFabric.ok(src, "Запрос отправлен игроку " + to.getGameProfile().name() + ", действует " + CONFIG.tpaExpireSeconds + " с");
	}

	/** Забирает запрос: from == null — последний, number — только с этим номером, 0 — любой. null, если такого уже нет. */
	static Map.Entry<UUID, Request> take(UUID to, UUID from, int number) {
		var requests = REQUESTS.get(to);
		if (requests == null) return null;
		requests.values().removeIf(Tpa::expired);
		if (from == null) return requests.pollLastEntry();
		Request r = requests.get(from);
		return r == null || number != 0 && r.id != number ? null : Map.entry(from, requests.remove(from));
	}

	static int answer(CommandSourceStack src, ServerPlayer who, int number, boolean accept) throws CommandSyntaxException {
		ServerPlayer to = src.getPlayerOrException();
		var taken = take(to.getUUID(), who == null ? null : who.getUUID(), number);
		if (taken == null) return UtilsFabric.fail(src, number == 0 ? "Нет активных запросов" : "Этот запрос уже недействителен");
		UUID id = taken.getKey();
		Request request = taken.getValue();
		ServerPlayer from = src.getServer().getPlayerList().getPlayer(id);
		if (from == null) return UtilsFabric.fail(src, "Игрок уже вышел");
		String name = to.getGameProfile().name();
		if (!accept) {
			DENIED.values().removeIf(Tpa::forgiven);
			DENIED.put(List.of(to.getUUID(), id), System.nanoTime());
			from.sendSystemMessage(Component.literal(name + " отклонил(а) запрос").withStyle(ChatFormatting.RED));
			return UtilsFabric.ok(src, "Запрос отклонён");
		}
		from.sendSystemMessage(Component.literal(name + " принял(а) запрос").withStyle(ChatFormatting.GREEN));
		UtilsFabric.ok(src, "Запрос принят");
		UUID goes = request.here ? to.getUUID() : from.getUUID(), stays = request.here ? from.getUUID() : to.getUUID();
		var players = src.getServer().getPlayerList();
		return Teleports.start(players.getPlayer(goes), () -> {
			ServerPlayer target = players.getPlayer(stays); // где он в момент телепорта
			return target == null || !target.isAlive() ? null : Place.of(target);
		}, "Вы телепортированы к " + players.getPlayer(stays).getGameProfile().name());
	}

	static void forget(UUID id) {
		REQUESTS.remove(id);
		DENIED.keySet().removeIf(k -> k.contains(id));
		REQUESTS.values().forEach(r -> r.remove(id));
	}

	/** Сервер остановлен. */
	static void clear() {
		REQUESTS.clear();
		DENIED.clear();
	}

	private static boolean forgiven(long denied) { return System.nanoTime() - denied > 60_000_000_000L; }

	/** Окно не помешает: игрок не в другом окне, не дерётся, не летит на элитрах и не спит. */
	private static boolean free(ServerPlayer p) {
		return p.isAlive() && !p.isSleeping() && !p.isFallFlying() && p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
				&& p.getLastDamageSource() == null && p.getLastHurtByMob() == null && (p.getLastHurtMob() == null || p.tickCount - p.getLastHurtMobTimestamp() > 100);
	}

	private static boolean expired(Request r) { return System.nanoTime() - r.time > CONFIG.tpaExpireSeconds * 1_000_000_000L; }

	private static Component button(String text, String command, ChatFormatting color) {
		return Component.literal(text).withStyle(s -> s.withColor(color).withClickEvent(new ClickEvent.RunCommand(command)));
	}
}
