package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import static net.minecraft.commands.Commands.literal;

/** /help для игроков: команды с описанием. В консоли и для /help команда остаётся справка Minecraft. */
class Help {
	private static final String[][] COMMANDS = {
			{"menu", "меню: телепорты, верстак, мусорка"},
			{"home [название]", "на точку дома"},
			{"sethome [название]", "сохранить точку дома"},
			{"homes", "ваши точки дома: телепорт, значки, поделиться, удаление"},
			{"delhome [название]", "удалить точку дома"},
			{"sharehome <ник> [название]", "открыть точку дома игроку"},
			{"unsharehome <ник> [название]", "закрыть точку дома для игрока"},
			{"visithome <ник> [название]", "на точку, которую вам открыл игрок"},
			{"tpa <ник>", "попроситься к игроку"},
			{"tpahere <ник>", "позвать игрока к себе"},
			{"tpaccept [ник]", "принять запрос"},
			{"tpdeny [ник]", "отклонить запрос"},
			{"tpacancel", "отозвать свои запросы"},
			{"tpaignore [ник]", "не получать запросы от игрока"},
			{"back", "туда, где были до телепорта или погибли"},
			{"spawn", "на спавн"},
			{"warp <название>", "на общую точку"},
			{"warps", "список общих точек"},
			{"rtp", "в случайное место"},
			{"craft", "верстак без блока"},
			{"trash", "мусорка, вещи исчезнут при закрытии"},
			{"afk", "отметиться отошедшим"},
			{"playtime [ник]", "время в игре"},
			{"seen <ник>", "когда игрок был на сервере"},
			{"msg <ник> <текст>", "личное сообщение"},
			{"setspawn", "поставить спавн здесь"},
			{"setwarp <название>", "создать общую точку"},
			{"delwarp <название>", "удалить общую точку"},
			{"utils", "настройки мода, /utils reload — перечитать файл"},
			{"restart [секунд]", "перезапуск с отсчётом"},
	};

	static void register(CommandDispatcher<CommandSourceStack> d) {
		var vanilla = d.getRoot().getChild("help").getCommand();
		d.register(literal("help").executes(c -> {
			if (c.getSource().getPlayer() == null || !Config.CONFIG.help) return vanilla.run(c);
			MutableComponent text = Component.literal("Команды (нажмите, чтобы вставить в чат):").withStyle(ChatFormatting.GOLD);
			for (String[] command : COMMANDS) {
				String name = command[0].split(" ")[0];
				var node = d.getRoot().getChild(name);
				if (node == null || !node.canUse(c.getSource())) continue; // выключена или не для этого игрока
				text.append("\n").append(Component.literal("/" + command[0]).withStyle(s -> s.withColor(ChatFormatting.GREEN)
						.withClickEvent(new ClickEvent.SuggestCommand("/" + name + (command[0].equals(name) ? "" : " ")))))
						.append(Component.literal(" — " + command[1]).withStyle(ChatFormatting.GRAY));
			}
			c.getSource().sendSuccess(() -> text, false);
			return 1;
		}));
	}
}
