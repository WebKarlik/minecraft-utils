package utilsfabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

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
		double rtt = -1;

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

	static boolean teleport(ServerPlayer p, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
		if (!p.isAlive()) return false;
		p.stopRiding();
		p.resetFallDistance();
		return p.teleportTo(level, x, y, z, Set.of(), yaw, pitch, true);
	}

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((d, access, env) -> { Tpa.register(d); Homes.register(d); });
		ServerLifecycleEvents.SERVER_STARTING.register(Homes::load);
		ServerLifecycleEvents.SERVER_STARTED.register(s -> Console.server = s);
		ServerPlayConnectionEvents.DISCONNECT.register((h, server) -> {
			STATS.remove(h.player.getUUID());
			Tpa.forget(h.player.getUUID());
		});
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (++tick % 20 != 0) return;
			List<ServerPlayer> players = server.getPlayerList().getPlayers();
			if (players.isEmpty()) return;
			long now = System.nanoTime();
			for (ServerPlayer p : players) {
				Stats s = STATS.computeIfAbsent(p.getUUID(), u -> new Stats());
				p.connection.send(new ClientboundPingPacket(s.ping(now)));
				p.connection.send(new ClientboundTabListPacket(Component.empty(),
						Component.literal("Ваш пинг / потери:").withStyle(ChatFormatting.GRAY).append(label(p))));
			}
			server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
					EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME), players));
		});
	}
}
