package utilsfabric;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

import static utilsfabric.Config.CONFIG;

/** Раз в секунду шлёт игроку ping-пакет (vanilla-клиент сам отвечает pong) и считает RTT и потери. */
public class UtilsFabric implements ModInitializer {
	static final int ID_BASE = 0x50460000;      // чтобы не пересекаться с чужими ping id
	static final long TIMEOUT_NS = 5_000_000_000L; // нет ответа за 5 с = потеря
	static final int WINDOW = 60;               // потери считаются за последние 60 пингов
	static final Map<UUID, Stats> STATS = new ConcurrentHashMap<>();
	int tick;

	static class Stats {
		final Map<Integer, Long> pending = new HashMap<>();
		final ArrayDeque<Boolean> window = new ArrayDeque<>(); // true = потерян
		int nextId;
		volatile double rtt = -1; // пишет сетевой поток, читает поток сервера

		synchronized void add(boolean lost) {
			window.addLast(lost);
			if (window.size() > WINDOW) window.removeFirst();
		}
		synchronized double loss() {
			if (window.isEmpty()) return 0;
			return 100.0 * window.stream().filter(b -> b).count() / window.size();
		}
		synchronized void pong(int id) {
			Long sent = pending.remove(id);
			if (sent == null) return;
			double ms = (System.nanoTime() - sent) / 1e6;
			rtt = rtt < 0 ? ms : rtt * 0.7 + ms * 0.3;
			add(false);
		}
		synchronized int ping(long now) {
			pending.values().removeIf(t -> { boolean old = now - t > TIMEOUT_NS; if (old) add(true); return old; });
			int id = ID_BASE | (nextId++ & 0xFFFF);
			pending.put(id, now);
			return id;
		}
	}

	public static void onPong(ServerPlayer p, int id) {
		if ((id & 0xFFFF0000) != ID_BASE) return;
		Stats s = STATS.get(p.getUUID());
		if (s != null) s.pong(id);
	}

	public static boolean tabStats() { return CONFIG.tabStats; }

	public static Component label(ServerPlayer p) {
		Stats s = STATS.get(p.getUUID());
		int ms = (int) Math.round(s != null && s.rtt >= 0 ? s.rtt : p.connection.latency());
		double loss = s != null ? s.loss() : 0;
		ChatFormatting c = ms < 80 ? ChatFormatting.GREEN : ms < 150 ? ChatFormatting.YELLOW
				: ms < 300 ? ChatFormatting.GOLD : ChatFormatting.RED;
		return Component.literal(" " + ms + "ms").withStyle(c)
				.append(Component.literal(String.format(" %.0f%%", loss))
						.withStyle(loss > 0 ? ChatFormatting.RED : ChatFormatting.GRAY));
	}

	static int ok(CommandSourceStack src, String text) {
		src.sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GREEN), false);
		return 1;
	}

	static int fail(CommandSourceStack src, String text) {
		src.sendFailure(Component.literal(text));
		return 0;
	}

	static Path worldFile(MinecraftServer server, String name) {
		return server.getWorldPath(LevelResource.ROOT).resolve("utils-fabric-" + name + ".json");
	}

	/** Подсказки по Tab; игрок null, если команду набирают в консоли. */
	static SuggestionProvider<CommandSourceStack> suggest(BiFunction<MinecraftServer, ServerPlayer, Collection<String>> values) {
		ServerOnlyCustomSuggestion s = (server, c, b) -> {
			ServerPlayer p = c.getSource().entity() instanceof ServerPlayer player ? player : null;
			String typed = b.getRemaining().toLowerCase(Locale.ROOT);
			values.apply(server, p).stream().filter(v -> v.toLowerCase(Locale.ROOT).startsWith(typed)).forEach(b::suggest);
			return b.buildFuture();
		};
		return s.toBrigadier();
	}

	/** Вторая строка внизу Tab: успевает ли сервер (20 TPS = успевает). */
	static Component load(MinecraftServer server) {
		double ms = server.getAverageTickTimeNanos() / 1e6, tps = Math.min(server.tickRateManager().tickrate(), 1000 / Math.max(ms, 0.001));
		return Component.literal(String.format(Locale.ROOT, "\nTPS %.1f, тик %.1f мс", tps, ms))
				.withStyle(tps >= 19 ? ChatFormatting.GREEN : tps >= 15 ? ChatFormatting.YELLOW : ChatFormatting.RED);
	}

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((d, access, env) -> {
			if (CONFIG.tpa) Tpa.register(d);
			if (CONFIG.homes) Homes.register(d);
			if (CONFIG.back) Teleports.register(d);
			if (CONFIG.warps) Warps.register(d);
			if (CONFIG.playerInfo) Players.register(d);
			if (CONFIG.afkMinutes > 0) Afk.register(d);
			Menus.register(d);
			if (CONFIG.rtp) Rtp.register(d);
			if (CONFIG.menu) TeleportMenu.register(d);
			if (CONFIG.help) Help.register(d);
			Restart.register(d);
		});
		ServerLifecycleEvents.SERVER_STARTING.register(server -> {
			Homes.load(server);
			Warps.load(server);
			Players.load(server);
		});
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			Console.server = server;
			if (CONFIG.sleepPercent >= 0) server.getGameRules().set(GameRules.PLAYERS_SLEEPING_PERCENTAGE, CONFIG.sleepPercent, server);
		});
		ServerPlayConnectionEvents.DISCONNECT.register((h, server) -> {
			STATS.remove(h.player.getUUID());
			Tpa.forget(h.player.getUUID());
			Players.left(h.player);
			Afk.forget(h.player.getUUID());
			Rtp.forget(h.player.getUUID());
		});
		ServerLivingEntityEvents.AFTER_DEATH.register((e, source) -> { if (e instanceof ServerPlayer p) Teleports.died(p); });
		ServerLivingEntityEvents.AFTER_DAMAGE.register((e, source, dealt, taken, blocked) -> {
			if (e instanceof ServerPlayer p) Teleports.cancel(p, "вы получили урон");
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			Teleports.tick(server);
			Rtp.tick(server);
			if (++tick % 20 != 0) return;
			Restart.tick(server);
			Afk.tick(server);
			if (!CONFIG.tabStats) return;
			List<ServerPlayer> players = server.getPlayerList().getPlayers();
			if (players.isEmpty()) return;
			long now = System.nanoTime();
			Component load = load(server);
			for (ServerPlayer p : players) {
				Stats s = STATS.computeIfAbsent(p.getUUID(), u -> new Stats());
				p.connection.send(new ClientboundPingPacket(s.ping(now)));
				p.connection.send(new ClientboundTabListPacket(Component.empty(),
						Component.literal("Ваш пинг / потери:").withStyle(ChatFormatting.GRAY).append(label(p)).append(load)));
			}
			server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
					EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME), players));
		});
	}
}
