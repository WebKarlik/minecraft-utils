package utilsfabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import com.google.gson.reflect.TypeToken;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.file.*;

/** Чтение и запись данных мода в JSON. Рядом с каждым файлом лежит .bak — копия последней удачной записи. */
class Store {
	static final Logger LOG = LoggerFactory.getLogger("utils-fabric");
	static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	/** Повреждённый файл восстанавливается из .bak; если нечем — исключение: с пустыми данными затрём настоящие. */
	static <T> T load(Path file, TypeToken<T> type, T empty) {
		Path bak = near(file, ".bak");
		if (!Files.exists(file) && !Files.exists(bak)) return empty;
		try {
			return read(file, type);
		} catch (JsonParseException | CharacterCodingException | NoSuchFileException bad) {
			T data;
			try {
				data = read(bak, type);
			} catch (IOException | JsonParseException e) {
				throw new IllegalStateException("Повреждён " + file + ", исправной копии .bak нет", bad);
			}
			try {
				if (Files.exists(file)) Files.move(file, near(file, ".corrupt-" + System.currentTimeMillis()));
			} catch (IOException e) {
				throw new UncheckedIOException("Не отложен повреждённый " + file, e);
			}
			save(file, data);
			LOG.warn("{} повреждён или пропал, данные восстановлены из {}. Повреждённый файл сохранён рядом как .corrupt-*: {}", file, bak, bad.toString());
			return data;
		} catch (IOException e) { // файл может быть цел, просто не читается: ничего не трогаем
			throw new UncheckedIOException("Не читается " + file, e);
		}
	}

	static <T> T read(Path file, TypeToken<T> type) throws IOException {
		T data = GSON.fromJson(Files.readString(file), type);
		if (data == null) throw new JsonParseException("файл пуст");
		return data;
	}

	/** Ошибка — UncheckedIOException, прежний файл при этом цел. */
	static void save(Path file, Object data) {
		try {
			String json = GSON.toJson(data); // до открытия файла: сбой здесь ничего не испортит
			Files.createDirectories(file.toAbsolutePath().getParent());
			write(file, json);
			try {
				write(near(file, ".bak"), json);
			} catch (IOException e) {
				LOG.warn("Не обновлена резервная копия {}: {}", file, e.toString());
			}
		} catch (IOException | RuntimeException e) {
			throw new UncheckedIOException("Не записан " + file, e instanceof IOException io ? io : new IOException(e));
		}
	}

	private static void write(Path file, String json) throws IOException {
		Path tmp = near(file, ".tmp");
		try {
			Files.writeString(tmp, json);
			try (FileChannel c = FileChannel.open(tmp, StandardOpenOption.WRITE)) { c.force(true); } // иначе при отключении питания файл может остаться пустым
			replace(tmp, file);
		} finally {
			Files.deleteIfExists(tmp);
		}
	}

	static void replace(Path from, Path to) throws IOException {
		try {
			Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
		} catch (AtomicMoveNotSupportedException e) {
			Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static Path near(Path file, String suffix) { return file.resolveSibling(file.getFileName() + suffix); }
}
