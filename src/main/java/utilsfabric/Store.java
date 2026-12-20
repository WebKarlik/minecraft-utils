package utilsfabric;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Чтение и запись данных мода в JSON. */
class Store {
	static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

	static <T> T load(Path file, TypeToken<T> type, T empty) {
		if (!Files.exists(file)) return empty;
		try {
			T data = GSON.fromJson(Files.readString(file), type);
			if (data != null) return data;
			throw new IOException("файл пуст");
		} catch (Exception e) { // с пустыми данными не запускаемся, иначе затрём настоящие
			throw new IllegalStateException("Повреждён " + file, e);
		}
	}

	static void save(Path file, Object data) {
		try {
			Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.writeString(tmp, GSON.toJson(data));
			Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}
}
