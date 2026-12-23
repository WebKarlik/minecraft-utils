package utilsfabric;

import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Path;

/** config/utils-fabric.json, читается при запуске сервера, меняется через /utils. */
class Config {
	boolean tabStats = true, tpa = true, homes = true, back = true, warps = true, playerInfo = true, trash = true, craft = true, rtp = true, help = true, menu = true, tpaWindow = true;
	int maxHomes = 5;
	int tpaExpireSeconds = 60;
	/** Сколько стоять на месте перед телепортом, 0 = сразу. */
	int teleportDelaySeconds = 3;
	/** false = /setwarp, /delwarp и /setspawn только для операторов. */
	boolean anyoneCanSetWarps = false;
	/** Процент спящих, чтобы пропустить ночь, -1 = не менять правило игры. */
	int sleepPercent = 50;
	/** Через сколько минут без действий игрок считается отошедшим, 0 = выключить AFK. */
	int afkMinutes = 5;
	/** /rtp: расстояние от спавна в блоках и пауза между телепортами. */
	int rtpMinDistance = 500, rtpMaxDistance = 5000, rtpCooldownSeconds = 300;

	/** Криперы не ломают блоки, эндермены их не берут, грядки не вытаптываются. */
	boolean protectFromCreepers = false, protectFromEndermen = false, protectFarmland = false;

	static final Config CONFIG = load();

	private static Path file() { return FabricLoader.getInstance().getConfigDir().resolve("utils-fabric.json"); }

	static void save() { Store.save(file(), CONFIG); }

	private static Config load() {
		Config c = Store.load(file(), TypeToken.get(Config.class), new Config());
		Store.save(file(), c); // допишет настройки, появившиеся в новой версии
		return c;
	}
}
