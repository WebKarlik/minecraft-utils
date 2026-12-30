package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;

import java.util.*;

import static utilsfabric.Config.CONFIG;

/** Отошедшие игроки: пометка в Tab, сообщение в чате, не учитываются при пропуске ночи. /afk — отойти сразу. */
public class Afk {
	private static final Set<UUID> AFK = new HashSet<>();
	/** Когда игрок написал /afk. */
	private static final Map<UUID, Long> MANUAL = new HashMap<>();

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(UtilsFabric.command("afk", () -> CONFIG.afkMinutes > 0).executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			MANUAL.put(p.getUUID(), Util.getMillis());
			update(p);
			UtilsFabric.names(c.getSource().getServer()); // пометка сразу, не дожидаясь секунды
			return 1;
		}));
	}

	/** Раз в секунду. */
	static void tick(MinecraftServer server) {
		if (CONFIG.afkMinutes > 0) server.getPlayerList().getPlayers().forEach(Afk::update);
	}

	private static void update(ServerPlayer p) {
		UUID id = p.getUUID();
		long last = p.getLastActionTime();
		// секунда запаса: сама команда и отпущенная клавиша тоже считаются действием
		if (MANUAL.getOrDefault(id, Long.MIN_VALUE) + 1000 < last) MANUAL.remove(id);
		boolean afk = !p.isSleeping() && (MANUAL.containsKey(id) || Util.getMillis() - last > CONFIG.afkMinutes * 60_000L);
		if (afk ? !AFK.add(id) : !AFK.remove(id)) return;
		p.level().updateSleepingPlayerList();
		p.level().getServer().getPlayerList().broadcastSystemMessage(Component.literal(p.getGameProfile().name()
				+ (afk ? " отошёл(ла)" : " снова здесь")).withStyle(ChatFormatting.GRAY), false);
	}

	/** Выключили в настройках: отошедшие снова учитываются при пропуске ночи. */
	static void off(MinecraftServer server) {
		boolean any = !AFK.isEmpty();
		clear();
		if (any) server.getAllLevels().forEach(ServerLevel::updateSleepingPlayerList);
	}

	static void clear() {
		AFK.clear();
		MANUAL.clear();
	}

	static void forget(UUID id) {
		AFK.remove(id);
		MANUAL.remove(id);
	}

	public static boolean is(ServerPlayer p) { return AFK.contains(p.getUUID()); }
}
