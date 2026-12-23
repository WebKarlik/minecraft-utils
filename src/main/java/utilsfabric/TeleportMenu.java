package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.ResolvableProfile;

import java.util.*;
import java.util.stream.Stream;

import static net.minecraft.commands.Commands.literal;
import static utilsfabric.Config.CONFIG;

/** Меню телепортов: окно сундука, где вместо вещей кнопки. Нажатие выполняет обычную команду мода, её правила и паузы действуют. */
class TeleportMenu {
	/** Команды без косой черты для левого и правого клика. */
	record Button(ItemStack icon, String left, String right) {}
	private static final List<MenuType<ChestMenu>> SIZES = List.of(MenuType.GENERIC_9x1, MenuType.GENERIC_9x2, MenuType.GENERIC_9x3,
			MenuType.GENERIC_9x4, MenuType.GENERIC_9x5, MenuType.GENERIC_9x6);
	private static final int PAGE = 45, BACK = 45, NEXT = 53; // если не влезло, нижний ряд — листание

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(literal("menu").executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			List<Button> all = new ArrayList<>();
			if (CONFIG.warps) all.add(button(Items.COMPASS, "Спавн", "spawn"));
			if (CONFIG.back) all.add(button(Items.RECOVERY_COMPASS, "Вернуться назад", "back"));
			if (CONFIG.rtp) all.add(button(Items.ENDER_PEARL, "Случайное место", "rtp"));
			for (var section : List.of(CONFIG.tpa ? players(p) : List.<Button>of(), CONFIG.homes ? homes(p) : List.<Button>of(), CONFIG.warps ? warps() : List.<Button>of())) {
				while (!section.isEmpty() && all.size() % 9 != 0) all.add(null); // каждый раздел с новой строки
				all.addAll(section);
			}
			return open(p, "Телепорты", all);
		}));
	}

	static List<Button> players(ServerPlayer me) {
		return me.level().getServer().getPlayerList().getPlayers().stream().filter(p -> p != me).map(p -> {
			String name = p.getGameProfile().name();
			ItemStack head = icon(Items.PLAYER_HEAD, name, "Левый клик: попроситься к игроку", "Правый клик: позвать к себе");
			head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(p.getGameProfile()));
			return new Button(head, "tpa " + name, "tpahere " + name);
		}).toList();
	}

	static List<Button> homes(ServerPlayer p) { return places(Homes.of(p), "Дом: ", "home "); }

	static List<Button> warps() { return places(Warps.data.warps, "Варп: ", "warp "); }

	private static List<Button> places(Map<String, Place> places, String prefix, String command) {
		return places.entrySet().stream().map(e -> {
			Place at = e.getValue();
			Item item = at.dim().equals("minecraft:the_nether") ? Items.NETHERRACK : at.dim().equals("minecraft:the_end") ? Items.END_STONE : Items.GRASS_BLOCK;
			return new Button(icon(item, prefix + e.getKey(), (int) Math.floor(at.x()) + " " + (int) Math.floor(at.y()) + " " + (int) Math.floor(at.z())),
					command + e.getKey(), command + e.getKey());
		}).toList();
	}

	private static Button button(Item item, String name, String command) { return new Button(icon(item, name), command, command); }

	private static ItemStack icon(Item item, String name, String... lore) {
		ItemStack stack = new ItemStack(item);
		stack.set(DataComponents.CUSTOM_NAME, text(name, ChatFormatting.GREEN));
		stack.set(DataComponents.LORE, new ItemLore(Stream.of(lore).map(l -> text(l, ChatFormatting.GRAY)).toList()));
		return stack;
	}

	private static Component text(String text, ChatFormatting color) {
		return Component.literal(text).withStyle(s -> s.withColor(color).withItalic(false));
	}

	static int open(ServerPlayer p, String title, List<Button> buttons) {
		int rows = Math.clamp((buttons.size() + 8) / 9, 1, 6);
		p.openMenu(new SimpleMenuProvider((id, inventory, who) -> new Menu(id, inventory, rows, buttons), Component.literal(title)));
		return 1;
	}

	private static class Menu extends ChestMenu {
		private final List<Button> buttons;
		private int page;

		Menu(int id, Inventory inventory, int rows, List<Button> buttons) {
			super(SIZES.get(rows - 1), id, inventory, new SimpleContainer(rows * 9), rows);
			this.buttons = buttons;
			fill();
		}

		private boolean paged() { return buttons.size() > 54; }

		private Button at(int slot) {
			int i = paged() ? page * PAGE + slot : slot;
			return paged() && slot >= PAGE || i >= buttons.size() ? null : buttons.get(i);
		}

		private void fill() {
			for (int slot = 0; slot < getContainer().getContainerSize(); slot++) {
				Button b = at(slot);
				getContainer().setItem(slot, b == null ? ItemStack.EMPTY : b.icon.copy());
			}
			if (!paged()) return;
			if (page > 0) getContainer().setItem(BACK, icon(Items.ARROW, "Назад"));
			if ((page + 1) * PAGE < buttons.size()) getContainer().setItem(NEXT, icon(Items.ARROW, "Дальше"));
		}

		/** Вещи не двигаются никогда: super не вызываем, клиенту сервер сам вернёт всё на места. */
		@Override public void clicked(int slot, int mouse, ContainerInput input, Player who) {
			if (input != ContainerInput.PICKUP || slot < 0 || slot >= getContainer().getContainerSize() || getContainer().getItem(slot).isEmpty()) return;
			Button b = at(slot);
			if (b == null) { // стрелка листания
				page += slot == NEXT ? 1 : -1;
				fill();
			} else if (who instanceof ServerPlayer p) {
				p.closeContainer();
				p.level().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), mouse == 1 ? b.right : b.left);
			}
		}

		@Override public ItemStack quickMoveStack(Player who, int slot) { return ItemStack.EMPTY; }
	}
}
