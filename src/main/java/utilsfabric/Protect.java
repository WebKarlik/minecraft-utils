package utilsfabric;

import static utilsfabric.Config.CONFIG;

/** Настройки защиты мира для миксинов. Правило игры mobGriefing не меняется: оно затронуло бы и жителей. */
public class Protect {
	public static boolean fromCreepers() { return CONFIG.protectFromCreepers; }
	public static boolean fromEndermen() { return CONFIG.protectFromEndermen; }
	public static boolean farmland() { return CONFIG.protectFarmland; }
}
