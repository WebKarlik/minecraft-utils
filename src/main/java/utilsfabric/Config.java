package utilsfabric;

import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** config/utils-fabric.json, читается при запуске сервера и по /utils reload, меняется через /utils. */
class Config {
	/** Допустимые значения числа и шаг в меню /utils. */
	@Retention(RetentionPolicy.RUNTIME) @interface Limit { int step() default 1; int min() default 0; int max(); }

	boolean tabStats = true, tpa = true, homes = true, back = true, warps = true, playerInfo = true, trash = true, craft = true, rtp = true, help = true, menu = true, tpaWindow = true;
	@Limit(max = 100) int maxHomes = 5;
	@Limit(step = 10, min = 10, max = 600) int tpaExpireSeconds = 60;
	/** Сколько стоять на месте перед телепортом, 0 = сразу. */
	@Limit(max = 60) int teleportDelaySeconds = 3;
	/** Урон отменяет ожидающий телепорт. */
	boolean cancelOnDamage = true;
	/** Сколько секунд после удара нельзя телепортироваться, 0 = можно. */
	@Limit(step = 5, max = 300) int combatSeconds = 0;
	/** false = /setwarp, /delwarp и /setspawn только для операторов. */
	boolean anyoneCanSetWarps = false;
	/** Процент спящих, чтобы пропустить ночь, -1 = не менять правило игры. */
	@Limit(step = 5, min = -1, max = 100) int sleepPercent = 50;
	/** Через сколько минут без действий игрок считается отошедшим, 0 = выключить AFK. */
	@Limit(max = 600) int afkMinutes = 5;
	/** /rtp: расстояние от спавна в блоках и пауза между телепортами. */
	@Limit(step = 500, max = 1_000_000) int rtpMinDistance = 500;
	@Limit(step = 500, min = 500, max = 1_000_000) int rtpMaxDistance = 5000;
	@Limit(step = 10, max = 86400) int rtpCooldownSeconds = 300;

	/** Криперы не ломают блоки, эндермены их не берут, грядки не вытаптываются. */
	boolean protectFromCreepers = false, protectFromEndermen = false, protectFarmland = false;

	static final Config CONFIG = new Config();
	private static Path file;

	/** При запуске. Удалённый файл создаётся заново со значениями по умолчанию. */
	static void load(Path from) {
		file = from;
		Config c = Files.exists(file) ? Store.load(file, TypeToken.get(Config.class), new Config()) : new Config();
		c.validate().forEach(w -> Store.LOG.warn("{}: {}", file, w));
		Store.save(file, c); // допишет настройки, появившиеся в новой версии
		CONFIG.become(c);
	}

	/** Читает файл заново, возвращает изменившиеся настройки, в fixed — исправленные. При ошибке действующие остаются. */
	static Set<String> reload(List<String> fixed) throws IOException {
		Config c = Store.read(file, TypeToken.get(Config.class));
		fixed.addAll(c.validate());
		if (!fixed.isEmpty()) Store.save(file, c);
		return CONFIG.become(c);
	}

	/** Меняет настройку и пишет файл; не записалось — остаётся прежняя. */
	void change(String name, Object value) {
		Object old = get(name);
		set(name, value);
		try {
			Store.save(file, this);
		} catch (UncheckedIOException e) {
			set(name, old);
			throw e;
		}
	}

	/** Ближайшее допустимое значение числа с учётом остальных настроек. */
	int fit(String name, long value) {
		Limit l = limit(name);
		return Math.clamp(value, name.equals("rtpMaxDistance") ? Math.max(l.min(), rtpMinDistance) : l.min(),
				name.equals("rtpMinDistance") ? Math.min(l.max(), rtpMaxDistance) : l.max());
	}

	/** Исправляет недопустимые числа и возвращает описание исправлений. */
	List<String> validate() {
		List<String> fixed = new ArrayList<>();
		for (Field f : fields()) {
			Limit l = f.getAnnotation(Limit.class);
			if (l == null) continue;
			int value = (int) get(f.getName()), good = Math.clamp(value, l.min(), l.max());
			if (value == good) continue;
			set(f.getName(), good);
			fixed.add(f.getName() + " = " + value + " заменено на " + good + ", допустимо от " + l.min() + " до " + l.max());
		}
		if (rtpMinDistance > rtpMaxDistance) {
			fixed.add("rtpMaxDistance = " + rtpMaxDistance + " меньше rtpMinDistance, заменено на " + rtpMinDistance);
			rtpMaxDistance = rtpMinDistance;
		}
		return fixed;
	}

	private Set<String> become(Config c) {
		Set<String> changed = new TreeSet<>();
		for (Field f : fields()) if (!get(f.getName()).equals(c.get(f.getName()))) {
			set(f.getName(), c.get(f.getName()));
			changed.add(f.getName());
		}
		return changed;
	}

	private static List<Field> fields() {
		return Arrays.stream(Config.class.getDeclaredFields()).filter(f -> f.getType() == boolean.class || f.getType() == int.class).toList();
	}

	/** null — это переключатель. */
	static Limit limit(String name) {
		try {
			return Config.class.getDeclaredField(name).getAnnotation(Limit.class);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	Object get(String name) {
		try {
			return Config.class.getDeclaredField(name).get(this);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private void set(String name, Object value) {
		try {
			Config.class.getDeclaredField(name).set(this, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}
}
