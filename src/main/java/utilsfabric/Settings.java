package utilsfabric;

import com.google.gson.JsonParseException;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import utilsfabric.Window.Button;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static net.minecraft.commands.Commands.literal;
import static utilsfabric.Config.CONFIG;

/** /utils — меню настроек мода для операторов, /utils reload — перечитать файл. Изменения действуют сразу и записываются в файл. */
class Settings {
	static final String TITLE = "Настройки мода";
	/** field — поле Config; границы чисел заданы там же. */
	private record Option(String field, String name, Item icon) {}

	/** null — перейти на новую строку. */
	private static final Option[] OPTIONS = {
			new Option("menu", "Меню /menu", Items.COMPASS),
			new Option("tpa", "Запросы /tpa", Items.PLAYER_HEAD),
			new Option("tpaWindow", "Окно с ответом на /tpa", Items.EMERALD),
			new Option("homes", "Точки дома", Items.NAME_TAG),
			new Option("back", "Возврат /back", Items.RECOVERY_COMPASS),
			new Option("warps", "Варпы и /spawn", Items.ENDER_EYE),
			new Option("anyoneCanSetWarps", "Варпы и спавн ставят все", Items.OAK_SIGN),
			new Option("rtp", "Случайное место /rtp", Items.ENDER_PEARL),
			new Option("tabStats", "Пинг и TPS в Tab", Items.REPEATER),
			new Option("playerInfo", "/playtime и /seen", Items.CLOCK),
			new Option("trash", "Мусорка /trash", Items.LAVA_BUCKET),
			new Option("craft", "Верстак /craft", Items.CRAFTING_TABLE),
			new Option("cancelOnDamage", "Урон отменяет телепорт", Items.SHIELD),
			new Option("help", "Список команд /help", Items.WRITABLE_BOOK),
			null,
			new Option("protectFromCreepers", "Криперы не ломают блоки", Items.CREEPER_HEAD),
			new Option("protectFromEndermen", "Эндермены не берут блоки", Items.ENDER_CHEST),
			new Option("protectFarmland", "Грядки не вытаптываются", Items.WHEAT),
			null,
			new Option("maxHomes", "Точек дома на игрока", Items.NAME_TAG),
			new Option("teleportDelaySeconds", "Ожидание перед телепортом, с", Items.FEATHER),
			new Option("combatSeconds", "Без телепорта после удара, с (0 — можно)", Items.IRON_SWORD),
			new Option("tpaExpireSeconds", "Срок запроса /tpa, с", Items.PAPER),
			new Option("rtpCooldownSeconds", "Пауза между /rtp, с", Items.CLOCK),
			new Option("rtpMinDistance", "/rtp: не ближе, блоков", Items.IRON_BOOTS),
			new Option("rtpMaxDistance", "/rtp: не дальше, блоков", Items.DIAMOND_BOOTS),
			new Option("afkMinutes", "AFK через, минут (0 — выключено)", Items.LEATHER_BOOTS),
			new Option("sleepPercent", "Должны спать, % (-1 — не менять)", Items.PHANTOM_MEMBRANE),
	};

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(literal("utils").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS))
				.executes(c -> Window.open(c.getSource().getPlayerOrException(), TITLE, Settings::buttons, null))
				.then(literal("reload").executes(c -> reload(c.getSource()))));
	}

	/** /utils reload — перечитать файл настроек. Точки, варпы и данные игроков не перечитываются. */
	private static int reload(CommandSourceStack src) {
		List<String> fixed = new ArrayList<>();
		Set<String> changed;
		try {
			changed = Config.reload(fixed);
		} catch (IOException | UncheckedIOException | JsonParseException e) {
			Store.LOG.error("Настройки не перечитаны, действуют прежние", e);
			return UtilsFabric.fail(src, "Настройки не прочитаны, действуют прежние: " + e.getMessage());
		}
		UtilsFabric.applyConfig(src.getServer(), changed);
		fixed.forEach(w -> Store.LOG.warn("Настройки: {}", w));
		String later = Stream.of(OPTIONS).filter(o -> o != null && later(o)).map(o -> o.name).collect(Collectors.joining(", "));
		return UtilsFabric.ok(src, (changed.isEmpty() ? "Настройки перечитаны, изменений нет" : "Настройки применены: " + String.join(", ", changed))
				+ (fixed.isEmpty() ? "" : "\nИсправлено: " + String.join("; ", fixed))
				+ (later.isEmpty() ? "" : "\nЗаработает после перезапуска: " + later));
	}

	/** Функция включена, но при запуске была выключена и команд у неё ещё нет. */
	private static boolean later(Option o) {
		return UtilsFabric.SKIPPED.contains(o.field) && (CONFIG.get(o.field) instanceof Integer n ? n > 0 : (boolean) CONFIG.get(o.field));
	}

	private static List<Button> buttons() {
		List<Button> all = new ArrayList<>();
		for (Option o : OPTIONS) {
			if (o != null) all.add(button(o));
			else do all.add(null); while (all.size() % 9 != 0);
		}
		return all;
	}

	private static Button button(Option o) {
		Object value = CONFIG.get(o.field);
		Config.Limit limit = Config.limit(o.field);
		boolean flag = limit == null, on = !flag || (boolean) value;
		ItemStack icon = flag
				? Window.icon(o.icon, on ? ChatFormatting.GREEN : ChatFormatting.RED, o.name, !on ? "Выключено" : later(o) ? "Заработает после перезапуска" : "Включено", "Нажмите, чтобы переключить")
				: Window.icon(o.icon, ChatFormatting.AQUA, o.name + ": " + value, "Левый клик: +" + limit.step() + ", правый: −" + limit.step(), later(o) ? "Заработает после перезапуска" : "С Shift в 10 раз больше");
		if (flag) icon.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, on);
		return new Button(icon, (p, right, shift) -> {
			MinecraftServer server = p.level().getServer();
			if (!Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS).test(p.createCommandSourceStack())) { // права сняли, пока окно открыто
				p.closeContainer();
				return;
			}
			if (flag) CONFIG.change(o.field, !(boolean) CONFIG.get(o.field));
			else {
				int now = (int) CONFIG.get(o.field);
				CONFIG.change(o.field, CONFIG.fit(o.field, (right ? now : Math.max(now, 0)) + (right ? -1L : 1L) * limit.step() * (shift ? 10 : 1)));
			}
			UtilsFabric.applyConfig(server, Set.of(o.field));
		});
	}
}
