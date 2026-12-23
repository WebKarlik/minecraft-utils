package utilsfabric;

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

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static net.minecraft.commands.Commands.literal;
import static utilsfabric.Config.CONFIG;

/** /utils — меню настроек мода для операторов. Изменения действуют сразу и записываются в файл. */
class Settings {
	/** field — поле Config; step 0 — переключатель. */
	private record Option(String field, String name, Item icon, int step, int min, int max) {
		Option(String field, String name, Item icon) { this(field, name, icon, 0, 0, 0); }
	}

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
			new Option("help", "Список команд /help", Items.WRITABLE_BOOK),
			null,
			new Option("protectFromCreepers", "Криперы не ломают блоки", Items.CREEPER_HEAD),
			new Option("protectFromEndermen", "Эндермены не берут блоки", Items.ENDER_CHEST),
			new Option("protectFarmland", "Грядки не вытаптываются", Items.WHEAT),
			null,
			new Option("maxHomes", "Точек дома на игрока", Items.NAME_TAG, 1, 0, 100),
			new Option("teleportDelaySeconds", "Ожидание перед телепортом, с", Items.FEATHER, 1, 0, 60),
			new Option("tpaExpireSeconds", "Срок запроса /tpa, с", Items.PAPER, 10, 10, 600),
			new Option("rtpCooldownSeconds", "Пауза между /rtp, с", Items.CLOCK, 10, 0, 86400),
			new Option("rtpMinDistance", "/rtp: не ближе, блоков", Items.IRON_BOOTS, 500, 0, 1_000_000),
			new Option("rtpMaxDistance", "/rtp: не дальше, блоков", Items.DIAMOND_BOOTS, 500, 500, 1_000_000),
			new Option("afkMinutes", "AFK через, минут (0 — выключено)", Items.LEATHER_BOOTS, 1, 0, 600),
			new Option("sleepPercent", "Должны спать, % (-1 — не менять)", Items.PHANTOM_MEMBRANE, 5, -1, 100),
	};

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(literal("utils").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS))
				.executes(c -> Window.open(c.getSource().getPlayerOrException(), "Настройки мода", Settings::buttons, null)));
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
		Object value = get(o);
		boolean flag = o.step == 0, on = flag ? (boolean) value : true;
		ItemStack icon = flag
				? Window.icon(o.icon, on ? ChatFormatting.GREEN : ChatFormatting.RED, o.name, !on ? "Выключено" : UtilsFabric.SKIPPED.contains(o.field) ? "Заработает после перезапуска" : "Включено", "Нажмите, чтобы переключить")
				: Window.icon(o.icon, ChatFormatting.AQUA, o.name + ": " + value, "Левый клик: +" + o.step + ", правый: −" + o.step, UtilsFabric.SKIPPED.contains(o.field) ? "Заработает после перезапуска" : "С Shift в 10 раз больше");
		if (flag) icon.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, on);
		return new Button(icon, (p, right, shift) -> {
			MinecraftServer server = p.level().getServer();
			if (!Commands.hasPermission(CommandPermissionLevels.LEVEL_ADMINS).test(p.createCommandSourceStack())) { // права сняли, пока окно открыто
				p.closeContainer();
				return;
			}
			if (flag) set(o, !(boolean) get(o));
			else set(o, Math.clamp((right ? (int) get(o) : Math.max((int) get(o), 0)) + (right ? -1 : 1) * o.step * (shift ? 10 : 1), o.min, o.max));
			UtilsFabric.applyConfig(server, o.field, flag);
			Config.save();
		});
	}

	private static Field field(Option o) throws NoSuchFieldException { return Config.class.getDeclaredField(o.field); }

	private static Object get(Option o) {
		try {
			return field(o).get(CONFIG);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}

	private static void set(Option o, Object value) {
		try {
			field(o).set(CONFIG, value);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException(e);
		}
	}
}
