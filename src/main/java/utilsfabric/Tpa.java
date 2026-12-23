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
import static utilsfabric.Config.CONFIG;

/** /tpa ник, /tpahere ник, /tpaccept [ник], /tpdeny [ник]. Без ника — последний запрос. */
class Tpa {
	/** here = позвать к себе, а не прийти самому */
	record Request(long time, boolean here) {}
	/** кому -> (от кого -> запрос), новые в конце */
	static final Map<UUID, LinkedHashMap<UUID, Request>> REQUESTS = new HashMap<>();
	/** [кому, от кого] -> когда отклонил: минуту после отказа окно не открываем, чтобы им не донимали */
	private static final Map<List<UUID>, Long> DENIED = new HashMap<>();

	static void register(CommandDispatcher<CommandSourceStack> d) {
		for (boolean here : new boolean[]{false, true})
			d.register(UtilsFabric.command(here ? "tpahere" : "tpa", () -> CONFIG.tpa).executes(c -> menu(c.getSource())).then(argument("player", player())
					.executes(c -> request(c.getSource(), getPlayer(c, "player"), here))));
		for (boolean accept : new boolean[]{true, false})
			d.register(UtilsFabric.command(accept ? "tpaccept" : "tpdeny", () -> CONFIG.tpa)
					.executes(c -> answer(c.getSource(), null, accept))
					.then(argument("player", player())
							.executes(c -> answer(c.getSource(), getPlayer(c, "player"), accept))));
	}

	/** Без ника — выбор игрока в меню. */
	private static int menu(CommandSourceStack src) throws CommandSyntaxException {
		if (!CONFIG.menu) return UtilsFabric.fail(src, "Укажите ник игрока");
		var players = TeleportMenu.players(src.getPlayerOrException());
		if (players.isEmpty()) return UtilsFabric.fail(src, "Других игроков на сервере нет");
		return Window.open(src.getPlayerOrException(), "К кому телепортироваться", players);
	}

	static int request(CommandSourceStack src, ServerPlayer to, boolean here) throws CommandSyntaxException {
		ServerPlayer from = src.getPlayerOrException();
		if (from == to) return UtilsFabric.fail(src, "Нельзя отправить запрос самому себе");
		var requests = REQUESTS.computeIfAbsent(to.getUUID(), u -> new LinkedHashMap<>());
		requests.values().removeIf(Tpa::expired);
		if (requests.containsKey(from.getUUID())) return UtilsFabric.fail(src, "Запрос уже отправлен, ждите ответа");
		requests.put(from.getUUID(), new Request(System.nanoTime(), here));
		String name = from.getGameProfile().name();
		to.sendSystemMessage(Component.literal(name + (here ? " зовёт вас к себе " : " хочет телепортироваться к вам "))
				.append(button("[Принять]", "/tpaccept " + name, ChatFormatting.GREEN)).append(" ")
				.append(button("[Отклонить]", "/tpdeny " + name, ChatFormatting.RED)));
		Long denied = DENIED.get(List.of(to.getUUID(), from.getUUID()));
		if (CONFIG.tpaWindow && free(to) && (denied == null || System.nanoTime() - denied > 60_000_000_000L))
			TeleportMenu.request(to, from, here);
		return UtilsFabric.ok(src, "Запрос отправлен игроку " + to.getGameProfile().name() + ", действует " + CONFIG.tpaExpireSeconds + " с");
	}

	static int answer(CommandSourceStack src, ServerPlayer who, boolean accept) throws CommandSyntaxException {
		ServerPlayer to = src.getPlayerOrException();
		var requests = REQUESTS.getOrDefault(to.getUUID(), new LinkedHashMap<>());
		requests.values().removeIf(Tpa::expired);
		UUID id = who != null ? who.getUUID() : requests.isEmpty() ? null : requests.lastEntry().getKey();
		Request request = id == null ? null : requests.remove(id);
		if (request == null) return UtilsFabric.fail(src, "Нет активных запросов");
		ServerPlayer from = src.getServer().getPlayerList().getPlayer(id);
		if (from == null) return UtilsFabric.fail(src, "Игрок уже вышел");
		String name = to.getGameProfile().name();
		if (!accept) {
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
