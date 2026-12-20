package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;

import static net.minecraft.commands.Commands.literal;
import static utilsfabric.Config.CONFIG;

/** /trash — мусорка, /craft — верстак без блока. */
class Menus {
	static void register(CommandDispatcher<CommandSourceStack> d) {
		if (CONFIG.trash) d.register(literal("trash").executes(c -> {
			// пока окно открыто, вещи можно забрать; при закрытии они пропадают вместе с контейнером
			c.getSource().getPlayerOrException().openMenu(new SimpleMenuProvider(
					(id, inventory, p) -> ChestMenu.threeRows(id, inventory, new SimpleContainer(27)),
					Component.literal("Мусорка: исчезнет при закрытии")));
			return 1;
		}));
		if (CONFIG.craft) d.register(literal("craft").executes(c -> {
			ServerPlayer player = c.getSource().getPlayerOrException();
			var access = ContainerLevelAccess.create(player.level(), player.blockPosition());
			player.openMenu(new SimpleMenuProvider((id, inventory, p) -> new CraftingMenu(id, inventory, access) {
				@Override public boolean stillValid(Player who) { return true; } // рядом нет блока верстака
			}, Component.translatable("container.crafting")));
			return 1;
		}));
	}
}
