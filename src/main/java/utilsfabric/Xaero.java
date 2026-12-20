package utilsfabric;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;

import java.util.Locale;

/**
 * Игрокам с Xaero's Minimap шлёт точку в его формате «поделиться точкой»:
 * мод прячет саму строку и показывает в чате кнопку добавления на карту.
 */
class Xaero {
	static final Identifier CHANNEL = Identifier.fromNamespaceAndPath("xaerominimap", "main");
	static final int COLOR = 10; // зелёный

	static void share(ServerPlayer p, String name, Homes.Home h) {
		if (ServerPlayNetworking.canSend(p, CHANNEL)) p.sendSystemMessage(Component.literal(format(name, h)));
	}

	/** xaero-waypoint:имя:метка:x:y:z:цвет:поворот:угол:измерение */
	static String format(String name, Homes.Home h) {
		String initial = name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
		return String.join(":", "xaero-waypoint", escape(name), escape(initial),
				"" + Mth.floor(h.x()), "" + Mth.floor(h.y()), "" + Mth.floor(h.z()),
				"" + COLOR, "false", "0", "Internal-" + escape(dimension(h.dim())) + "-waypoints");
	}

	/** overworld, the_nether, the_end; для модов dim%мод$путь */
	static String dimension(String id) {
		if (id.matches("minecraft:(overworld|the_nether|the_end)")) return id.substring("minecraft:".length());
		return "dim%" + id.replace('/', '%').replace(':', '$');
	}

	static String escape(String s) {
		return s.replace(":", "^col^").replace("-", "^min^").replace("_", "-").replace("*", "^ast^");
	}
}
