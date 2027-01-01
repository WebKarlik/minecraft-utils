package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Supplier;

import static utilsfabric.Config.CONFIG;

/** Все телепорты мода: ожидание на месте, отмена при движении или уроне, /back. */
class Teleports {
	private static class Waiting {
		final Supplier<Place> to; final String done; final Runnable arrived; final Vec3 from; final ServerLevel level;
		int ticks = CONFIG.teleportDelaySeconds * 20;
		Waiting(ServerPlayer p, Supplier<Place> to, String done, Runnable arrived) { this.to = to; this.done = done; this.arrived = arrived; from = p.position(); level = p.level(); }
	}
	private static final Map<UUID, Waiting> WAITING = new HashMap<>();
	private static final Map<UUID, Place> LAST = new HashMap<>();

	/** to вычисляется в момент телепорта; null = цели уже нет. */
	static int start(ServerPlayer p, Supplier<Place> to, String done) { return start(p, to, done, null); }

	/** arrived выполняется после удачного телепорта; задан только у /rtp. */
	static int start(ServerPlayer p, Supplier<Place> to, String done, Runnable arrived) {
		if (arrived == null) Rtp.cancel(p); // иначе найденное место перебьёт этот телепорт
		if (CONFIG.teleportDelaySeconds <= 0) return finish(p, to, done, arrived) ? 1 : 0;
		WAITING.put(p.getUUID(), new Waiting(p, to, done, arrived));
		say(p, "Телепорт через " + CONFIG.teleportDelaySeconds + " с, не двигайтесь", ChatFormatting.YELLOW);
		return 1;
	}

	static void tick(MinecraftServer server) {
		for (UUID id : List.copyOf(WAITING.keySet())) {
			Waiting w = WAITING.get(id);
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			if (p == null) WAITING.remove(id);
			else if (p.level() != w.level || p.position().distanceToSqr(w.from) > 0.25) cancel(p, "вы сдвинулись");
			else if (--w.ticks <= 0) {
				WAITING.remove(id);
				finish(p, w.to, w.done, w.arrived);
			}
		}
	}

	static void cancel(ServerPlayer p, String why) {
		if (WAITING.remove(p.getUUID()) != null) say(p, "Телепорт отменён: " + why, ChatFormatting.RED);
	}

	/** Отменяет ожидающие /rtp, остальные телепорты не трогает. */
	static void cancelRtp(MinecraftServer server, String why) {
		for (var e : List.copyOf(WAITING.entrySet())) {
			if (e.getValue().arrived == null) continue;
			ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
			if (p != null) cancel(p, why);
		}
	}

	private static boolean finish(ServerPlayer p, Supplier<Place> to, String done, Runnable arrived) {
		Place place = p.isAlive() ? to.get() : null, before = Place.of(p);
		ServerLevel level = place == null ? null : place.level(p.level().getServer());
		if (level != null) {
			p.stopRiding();
			p.resetFallDistance();
		}
		if (level == null || !p.teleportTo(level, place.x(), place.y(), place.z(), Set.of(), place.yaw(), place.pitch(), true)) {
			say(p, "Сейчас телепортировать нельзя", ChatFormatting.RED);
			return false;
		}
		LAST.put(p.getUUID(), before);
		if (arrived != null) arrived.run();
		say(p, done, ChatFormatting.GREEN);
		return true;
	}

	/** Вышел: ожидание не должно дождаться его возвращения. Место для /back остаётся. */
	static void forget(UUID id) { WAITING.remove(id); }

	/** Сервер остановлен. */
	static void clear() {
		WAITING.clear();
		LAST.clear();
	}

	static void died(ServerPlayer p) {
		WAITING.remove(p.getUUID());
		LAST.put(p.getUUID(), Place.of(p));
	}

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(UtilsFabric.command("back", () -> CONFIG.back).executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			Place last = LAST.get(p.getUUID());
			if (last == null) return UtilsFabric.fail(c.getSource(), "Возвращаться некуда");
			ServerLevel level = last.level(c.getSource().getServer());
			if (level != null && last.y() < level.getMinY()) return UtilsFabric.fail(c.getSource(), "Вы погибли в пустоте, туда нельзя");
			return start(p, () -> last, "Вы вернулись");
		}));
	}

	private static void say(ServerPlayer p, String text, ChatFormatting color) {
		p.sendSystemMessage(Component.literal(text).withStyle(color));
	}
}
