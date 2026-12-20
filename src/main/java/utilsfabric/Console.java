package utilsfabric;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.commands.ServerPlayerSuggestionContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionSet;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.appender.ConsoleAppender;
import org.apache.logging.log4j.core.config.AppenderRef;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;
import org.jline.reader.*;
import org.jline.reader.impl.DefaultParser;
import org.jline.terminal.TerminalBuilder;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/** Консоль сервера: Tab дополняет команды, стрелки вверх/вниз листают историю. */
public class Console {
	static volatile MinecraftServer server;
	private static LineReader reader;
	private static boolean plain; // ввод не из терминала: работаем как обычная консоль

	/** Вызывается вместо BufferedReader.readLine() в потоке консоли. */
	public static String readLine(BufferedReader original) throws IOException {
		if (reader == null && !plain) start();
		if (plain) return original.readLine();
		for (int eof = 0; ; eof++) {
			try {
				return reader.readLine("> ").stripTrailing(); // пробел после Tab команды считают ошибкой
			} catch (UserInterruptException e) {
				return "stop"; // Ctrl+C и раньше останавливал сервер
			} catch (EndOfFileException e) {
				if (eof == 20) return null; // случайный Ctrl+D не должен отключать консоль
			}
		}
	}

	private static void start() {
		try {
			var terminal = TerminalBuilder.builder().system(true).dumb(false).provider("exec")
					.encoding(StandardCharsets.UTF_8).build();
			DefaultParser parser = new DefaultParser();
			parser.setEscapeChars(new char[0]);
			parser.setQuoteChars(new char[0]);
			reader = LineReaderBuilder.builder().terminal(terminal).parser(parser).completer(Console::complete)
					.option(LineReader.Option.DISABLE_EVENT_EXPANSION, true).build();
			redirectLog();
		} catch (Exception | LinkageError e) {
			plain = true;
			System.err.println("[utils-fabric] Консоль без Tab: " + e);
		}
	}

	private static void complete(LineReader r, ParsedLine line, List<Candidate> out) {
		MinecraftServer s = server;
		if (s == null) return;
		String text = line.line().substring(0, line.cursor());
		int slash = text.startsWith("/") ? 1 : 0, word = line.cursor() - line.wordCursor();
		try {
			// подсказки считает поток сервера; он может быть занят, поэтому ждём недолго
			var found = CompletableFuture.supplyAsync(() -> s.getCommands().suggestionBox()
					.parse(text.substring(slash), new Context(s)).computeSuggestions(), s)
					.thenCompose(f -> f).get(2, TimeUnit.SECONDS);
			for (var x : found.getList()) {
				int from = x.getRange().getStart() + slash;
				String value = from >= word ? text.substring(word, from) + x.getText()
						: x.getText().length() > word - from ? x.getText().substring(word - from) : null;
				if (value != null) out.add(new Candidate(value));
			}
		} catch (Exception e) {
			// нет подсказок
		}
	}

	/** Подсказкам в 26.4 нужен игрок: даём фиктивного, но с правами консоли. */
	private static class Context extends ServerPlayerSuggestionContext {
		private final PermissionSet permissions;
		Context(MinecraftServer s) {
			super(FakePlayer.get(s.overworld()));
			permissions = s.createCommandSourceStack().permissions();
		}
		@Override public PermissionSet permissions() { return permissions; }
	}

	/** Лог печатается над строкой ввода, чтобы не рвать её. */
	private static void redirectLog() {
		LoggerContext ctx = (LoggerContext) LogManager.getContext(false);
		LoggerConfig root = ctx.getConfiguration().getRootLogger();
		for (Appender old : new ArrayList<>(root.getAppenders().values())) {
			if (!(old instanceof ConsoleAppender)) continue;
			AppenderRef ref = root.getAppenderRefs().stream().filter(a -> a.getRef().equals(old.getName())).findFirst().orElse(null);
			Appender ours = new AboveInput((ConsoleAppender) old);
			ours.start();
			root.addAppender(ours, ref == null ? null : ref.getLevel(), ref == null ? null : ref.getFilter());
			root.removeAppender(old.getName());
		}
		ctx.updateLoggers();
	}

	/** Печатает в своём потоке: иначе сервер, пишущий в лог, и Tab, ждущий сервер, заблокируют друг друга. */
	private static class AboveInput extends AbstractAppender {
		private static final String END = new String();
		private final BlockingQueue<String> queue = new LinkedBlockingQueue<>();
		private final Thread printer = new Thread(this::print, "utils-fabric console");

		AboveInput(ConsoleAppender old) {
			super("UtilsFabricConsole-" + old.getName(), old.getFilter(), old.getLayout(), true, Property.EMPTY_ARRAY);
			printer.setDaemon(true);
		}
		@Override public void start() { super.start(); printer.start(); }
		@Override public void append(LogEvent e) { queue.add(new String(getLayout().toByteArray(e), StandardCharsets.UTF_8)); }
		@Override public boolean stop(long timeout, TimeUnit unit) {
			queue.add(END); // допечатать остаток перед выходом
			try { printer.join(2000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
			return super.stop(timeout, unit);
		}
		@SuppressWarnings("StringEquality")
		private void print() {
			try {
				for (String s; (s = queue.take()) != END; ) reader.printAbove(s);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}
	}
}
