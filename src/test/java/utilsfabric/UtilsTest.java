package utilsfabric;

import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Всё, что проверяется без запуска сервера: настройки, файлы, перенос точек, общие точки, потери, запросы. */
class UtilsTest {
	static final UUID A = new UUID(1, 1), B = new UUID(2, 2), C = new UUID(3, 3);
	static final TypeToken<Map<String, Integer>> MAP = new TypeToken<>() {};
	@TempDir Path dir;
	Path file, old, homes, backup;

	@BeforeEach void paths() {
		file = dir.resolve("a/b/data.json");
		old = dir.resolve("utils-fabric-homes.json");
		homes = dir.resolve("utils-fabric-homes");
		backup = dir.resolve("utils-fabric-homes-backup.json");
		Tpa.clear();
	}

	static Place place(double x, Map<UUID, String> shared) { return new Place("minecraft:the_nether", x, 70.25, -3.1, 12.5f, -7.3f, "minecraft:diamond", shared); }

	List<String> files() throws IOException { try (var s = Files.list(dir)) { return s.map(p -> p.getFileName().toString()).sorted().toList(); } }

	// --- файлы

	@Test void savesAndLoads() throws IOException {
		assertEquals(Map.of(), Store.load(file, MAP, Map.of()));
		Store.save(file, Map.of("a", 1));
		Store.save(file, Map.of("a", 2));
		assertEquals(Map.of("a", 2), Store.load(file, MAP, Map.of()));
		assertEquals(Files.readString(file), Files.readString(file.resolveSibling("data.json.bak")));
		assertFalse(Files.exists(file.resolveSibling("data.json.tmp")));
	}

	@Test void restoresFromBackup() throws IOException {
		for (String bad : List.of("{\"a\": ", "", "null", "[1]")) {
			Store.save(file, Map.of("a", 1));
			Files.writeString(file, bad);
			assertEquals(Map.of("a", 1), Store.load(file, MAP, Map.of()));
			assertEquals(Map.of("a", 1), Store.read(file, MAP));
			try (var s = Files.list(file.getParent())) {
				Path corrupt = s.filter(p -> p.toString().contains(".corrupt-")).findFirst().orElseThrow();
				assertEquals(bad, Files.readString(corrupt));
				Files.delete(corrupt);
			}
		}
		Files.delete(file);
		assertEquals(Map.of("a", 1), Store.load(file, MAP, Map.of()));
	}

	@Test void keepsCorruptedWithoutBackup() throws IOException {
		Files.createDirectories(file.getParent());
		Files.writeString(file, "{oops");
		assertThrows(IllegalStateException.class, () -> Store.load(file, MAP, Map.of()));
		Files.writeString(file.resolveSibling("data.json.bak"), "{oops too");
		assertThrows(IllegalStateException.class, () -> Store.load(file, MAP, Map.of()));
		assertEquals("{oops", Files.readString(file));
	}

	@Test void failedSaveKeepsOldFile() throws IOException {
		Store.save(file, Map.of("a", 1));
		assertThrows(UncheckedIOException.class, () -> Store.save(file, Map.of("a", Double.NaN)));
		Files.createDirectories(file.resolveSibling("data.json.tmp/x")); // временный файл не создать
		assertThrows(UncheckedIOException.class, () -> Store.save(file, Map.of("a", 2)));
		assertEquals(Map.of("a", 1), Store.read(file, MAP));
	}

	// --- настройки

	@Test void fixesConfig() {
		Config c = new Config();
		assertEquals(List.of(), c.validate());
		c.sleepPercent = -1; c.afkMinutes = 0; c.teleportDelaySeconds = 0; c.maxHomes = 0; c.rtpCooldownSeconds = 0; c.rtpMinDistance = 0;
		assertEquals(List.of(), c.validate());
		c.maxHomes = -5; c.tpaExpireSeconds = 0; c.teleportDelaySeconds = Integer.MAX_VALUE; c.sleepPercent = -2; c.afkMinutes = -1; c.rtpCooldownSeconds = Integer.MIN_VALUE;
		c.rtpMinDistance = 7000; c.rtpMaxDistance = 5000;
		assertEquals(7, c.validate().size());
		assertArrayEquals(new int[]{0, 10, 60, -1, 0, 0, 7000, 7000}, new int[]{c.maxHomes, c.tpaExpireSeconds, c.teleportDelaySeconds, c.sleepPercent, c.afkMinutes, c.rtpCooldownSeconds, c.rtpMinDistance, c.rtpMaxDistance});
		c.rtpMinDistance = Integer.MAX_VALUE; c.rtpMaxDistance = -1;
		c.validate();
		assertEquals(1_000_000, c.rtpMinDistance);
		assertEquals(1_000_000, c.rtpMaxDistance);
	}

	@Test void menuKeepsDistancesInOrder() {
		Config c = new Config();
		assertEquals(5000, c.fit("rtpMinDistance", 5500));
		assertEquals(500, c.fit("rtpMaxDistance", 0));
		c.rtpMinDistance = 3000;
		assertEquals(3000, c.fit("rtpMaxDistance", 2500));
		assertEquals(0, c.fit("maxHomes", -10));
		assertEquals(-1, c.fit("sleepPercent", -6));
	}

	@Test void reloadsConfig() throws IOException {
		Files.createDirectories(file.getParent());
		Files.writeString(file, "{\"maxHomes\": 7, \"tpa\": false}");
		Config.load(file);
		assertEquals(7, Config.CONFIG.maxHomes);
		assertTrue(Files.readString(file).contains("protectFarmland"));
		List<String> fixed = new ArrayList<>();
		assertEquals(Set.of(), Config.reload(fixed));
		Files.writeString(file, "{\"maxHomes\": 900, \"tpa\": true}");
		assertEquals(Set.of("maxHomes", "tpa"), Config.reload(fixed));
		assertEquals(1, fixed.size());
		assertEquals(100, Config.CONFIG.maxHomes);
		for (String bad : List.of("{\"maxHomes\": 3,", "{\"maxHomes\": 99999999999}", "")) {
			Files.writeString(file, bad);
			assertThrows(JsonParseException.class, () -> Config.reload(new ArrayList<>()));
			assertEquals(bad, Files.readString(file));
			assertEquals(100, Config.CONFIG.maxHomes);
		}
		Files.delete(file);
		assertThrows(IOException.class, () -> Config.reload(new ArrayList<>()));
		Files.createDirectories(file.resolveSibling("data.json.tmp/x"));
		assertThrows(UncheckedIOException.class, () -> Config.CONFIG.change("maxHomes", 3));
		assertEquals(100, Config.CONFIG.maxHomes);
	}

	// --- перенос точек дома

	Map<UUID, TreeMap<String, Place>> oldHomes() {
		Map<UUID, TreeMap<String, Place>> all = new HashMap<>();
		all.put(A, new TreeMap<>(Map.of("мой дом", place(1.5, Map.of(B, "Bob", C, "Carl")), "home", new Place("minecraft:overworld", 1e-7, 64, 3, 0, 0))));
		all.put(B, new TreeMap<>(Map.of("база", place(-0.0, null))));
		all.put(C, new TreeMap<>());
		return all;
	}

	void checkMoved() {
		var all = oldHomes();
		for (UUID id : List.of(A, B, C)) assertEquals(all.get(id), Homes.of(id));
		assertEquals(List.of(new Homes.Ref(A, "мой дом")), List.copyOf(Homes.openTo(B)));
	}

	@Test void migratesOnce() throws IOException {
		Files.writeString(old, Store.GSON.toJson(oldHomes()));
		String before = Files.readString(old);
		Homes.load(dir);
		checkMoved();
		assertEquals(before, Files.readString(backup));
		assertEquals(List.of("utils-fabric-homes", "utils-fabric-homes-backup.json"), files());
		Homes.put(A, "home", null);
		Homes.load(dir);
		assertEquals(Set.of("мой дом"), Homes.of(A).keySet());
		Files.writeString(old, before.replace("база", "старая база")); // вернулся файл от прежней версии мода
		Homes.load(dir);
		assertEquals(Set.of("мой дом"), Homes.of(A).keySet());
		assertEquals(Set.of("база"), Homes.of(B).keySet());
		assertTrue(Files.exists(old));
	}

	@Test void resumesInterrupted() throws IOException {
		Files.writeString(old, Store.GSON.toJson(oldHomes()));
		Files.writeString(dir.resolve("utils-fabric-homes-backup.json.tmp"), "{обрыв");
		Path part = Files.createDirectories(dir.resolve("utils-fabric-homes.part"));
		Store.save(part.resolve(A + ".json"), Map.of("чужая", place(9, null)));
		Files.writeString(part.resolve(new UUID(9, 9) + ".json"), "{обрыв");
		Homes.load(dir);
		checkMoved();
		assertEquals(Map.of(), Homes.of(new UUID(9, 9)));
		Files.copy(backup, old); // обрыв после переноса, но до удаления исходного файла
		Homes.put(A, "home", null);
		Homes.load(dir);
		assertFalse(Files.exists(old));
		assertEquals(Set.of("мой дом"), Homes.of(A).keySet());
	}

	@Test void brokenOldFileStaysIntact() throws IOException {
		Files.writeString(old, "{\"" + A + "\": {");
		assertThrows(IllegalStateException.class, () -> Homes.load(dir));
		assertEquals(List.of("utils-fabric-homes.json"), files());
	}

	// --- точки и доступ к ним

	@Test void savesOnlyOwner() throws IOException {
		Homes.load(dir);
		Homes.put(A, "home", place(1, null));
		Homes.put(B, "home", place(2, null));
		String b = Files.readString(homes.resolve(B + ".json"));
		Files.delete(homes.resolve(B + ".json"));
		Homes.put(A, "second", place(3, null));
		assertFalse(Files.exists(homes.resolve(B + ".json")));
		Homes.load(dir); // остался только .bak
		assertEquals(b, Files.readString(homes.resolve(B + ".json")));
		assertEquals(2, Homes.of(A).size());
	}

	@Test void failedSaveKeepsMemory() throws IOException {
		Homes.load(dir);
		Homes.put(A, "home", place(1, null));
		Files.createDirectories(homes.resolve(A + ".json.tmp/x"));
		assertThrows(UncheckedIOException.class, () -> Homes.share(A, "home", B, "Bob"));
		assertThrows(UncheckedIOException.class, () -> Homes.put(A, "home", null));
		assertEquals(Map.of("home", place(1, null)), Homes.of(A));
		assertTrue(Homes.openTo(B).isEmpty());
	}

	@Test void indexesShared() {
		Homes.load(dir);
		var home = new Homes.Ref(A, "home");
		Homes.put(A, "home", place(1, null));
		Homes.share(A, "home", B, "Bob");
		Homes.share(A, "home", B, "Bob");
		Homes.share(A, "home", C, "Carl");
		assertEquals(List.of(home), List.copyOf(Homes.openTo(B)));
		Homes.put(A, "home", place(5, Homes.of(A).get("home").shared())); // переставил точку
		assertEquals(5, Homes.shared(A, "home", B).x());
		Homes.load(dir);
		assertEquals(List.of(home), List.copyOf(Homes.openTo(B)));
		Homes.share(A, "home", B, null);
		assertTrue(Homes.openTo(B).isEmpty());
		assertNull(Homes.shared(A, "home", B));
		assertEquals(List.of(home), List.copyOf(Homes.openTo(C)));
		Homes.put(A, "home", null);
		assertTrue(Homes.openTo(C).isEmpty());
		Homes.share(A, "home", B, "Bob"); // точки уже нет
		assertTrue(Homes.openTo(B).isEmpty());
	}

	// --- потери и запросы

	@Test void countsLoss() {
		var s = new UtilsFabric.Stats();
		assertEquals(0, s.loss());
		var random = new Random(1);
		var last = new ArrayDeque<Boolean>();
		for (int i = 0; i < 500; i++) {
			boolean lost = random.nextInt(4) == 0;
			s.add(lost);
			last.add(lost);
			if (last.size() > UtilsFabric.WINDOW) last.remove();
			assertEquals(100.0 * last.stream().filter(b -> b).count() / last.size(), s.loss());
		}
		var t = new UtilsFabric.Stats();
		int id = t.ping(0);
		t.ping(UtilsFabric.TIMEOUT_NS + 1);
		assertEquals(100, t.loss());
		t.pong(id); // опоздавший ответ уже посчитан потерянным
		assertEquals(100, t.loss());
	}

	static void ask(UUID from, int id, long ageSeconds) {
		Tpa.REQUESTS.computeIfAbsent(A, u -> new LinkedHashMap<>()).put(from, new Tpa.Request(id, System.nanoTime() - ageSeconds * 1_000_000_000L, id % 2 == 0));
	}

	@Test void takesOnlyActualRequest() {
		Config.CONFIG.tpaExpireSeconds = 60;
		assertNull(Tpa.take(A, null, 0));
		ask(B, 1, 61);
		assertNull(Tpa.take(A, B, 1));
		ask(B, 2, 0);
		assertNull(Tpa.take(A, B, 1)); // кнопка прежнего запроса
		assertEquals(2, Tpa.take(A, B, 2).getValue().id());
		assertNull(Tpa.take(A, B, 2));
		ask(B, 3, 0);
		ask(C, 4, 0);
		assertEquals(C, Tpa.take(A, null, 0).getKey());
		assertEquals(3, Tpa.take(A, B, 0).getValue().id());
		assertNull(Tpa.take(A, null, 0));
	}

	@Test void cancelsOwnRequests() {
		Config.CONFIG.tpaExpireSeconds = 60;
		ask(B, 1, 0);
		ask(C, 2, 0);
		assertEquals(List.of(A), Tpa.cancel(B));
		assertEquals(List.of(), Tpa.cancel(B));
		assertEquals(10, Tpa.paused(A, B));
		assertEquals(0, Tpa.paused(A, C));
		assertEquals(C, Tpa.take(A, null, 0).getKey());
		assertNull(Tpa.take(A, null, 0));
		ask(C, 3, 61);
		assertEquals(List.of(), Tpa.cancel(C)); // истёкший
	}

	@Test void pausesAfterDenial() {
		Tpa.pause(A, B, 60);
		Tpa.forget(B); // перезаход паузу не снимает
		assertEquals(60, Tpa.paused(A, B));
		assertEquals(0, Tpa.paused(B, A));
		Tpa.pause(A, B, 0);
		assertEquals(0, Tpa.paused(A, B));
	}

	@Test void ignoresAndRemembers() {
		Ignore.load(file);
		Ignore.set(A, B, "Bob");
		Ignore.set(A, C, "Carl");
		Ignore.set(A, B, null);
		Ignore.load(file);
		assertEquals(Map.of(C, "Carl"), Ignore.of(A));
		assertEquals(Map.of(), Ignore.of(C));
	}

	@Test void matchesIgnoringCase() {
		assertEquals("Дом", UtilsFabric.match(List.of("Дом", "база"), "дОм"));
		assertEquals("дом", UtilsFabric.match(List.of("Дом", "дом"), "дом"));
		assertEquals("ДОМ", UtilsFabric.match(List.of("Дом", "дом"), "ДОМ")); // непонятно, какой из двух
		assertEquals("шахта", UtilsFabric.match(List.of("Дом"), "шахта"));
	}
}
