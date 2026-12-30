package utilsfabric;

import net.minecraft.ChatFormatting;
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

import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Окно сундука, где вместо вещей кнопки. Клиенту моды не нужны. */
class Window extends ChestMenu {
	interface Action { void run(ServerPlayer p, boolean right, boolean shift); }
	/** В списке кнопок null — пустое место. */
	record Button(ItemStack icon, Action action) {}

	private static final List<MenuType<ChestMenu>> SIZES = List.of(MenuType.GENERIC_9x1, MenuType.GENERIC_9x2, MenuType.GENERIC_9x3,
			MenuType.GENERIC_9x4, MenuType.GENERIC_9x5, MenuType.GENERIC_9x6);
	private static final int PAGE = 45, BACK = 45, NEXT = 53; // если не влезло, нижний ряд — листание

	private final String title;
	private final Supplier<List<Button>> source;
	private final BiConsumer<ServerPlayer, Item> pick; // нажатие на вещь в своём инвентаре, может быть null
	private List<Button> buttons;
	private int page;

	private Window(int id, Inventory inventory, String title, List<Button> buttons, Supplier<List<Button>> source, BiConsumer<ServerPlayer, Item> pick) {
		super(SIZES.get(rows(buttons) - 1), id, inventory, new SimpleContainer(rows(buttons) * 9), rows(buttons));
		this.title = title;
		this.source = source;
		this.pick = pick;
		fill(buttons);
	}

	private static int rows(List<Button> buttons) { return Math.clamp((buttons.size() + 8) / 9, 1, 6); }

	static int open(ServerPlayer p, String title, List<Button> buttons) { return open(p, title, () -> buttons, null); }

	/** source вызывается заново после каждого нажатия, если окно осталось открытым. */
	static int open(ServerPlayer p, String title, Supplier<List<Button>> source, BiConsumer<ServerPlayer, Item> pick) {
		List<Button> buttons = source.get();
		p.openMenu(new SimpleMenuProvider((id, inventory, who) -> new Window(id, inventory, title, buttons, source, pick), Component.literal(title)));
		return 1;
	}

	/** Функцию выключили: открытые окна мода, кроме настроек, больше не действуют. */
	static void closeAll(List<ServerPlayer> players) {
		for (ServerPlayer p : players) if (p.containerMenu instanceof Window w && !w.title.equals(Settings.TITLE)) p.closeContainer();
	}

	/** Закрыть окно и выполнить команду от имени игрока: её права, правила и паузы действуют. */
	static Action command(String command) {
		return (p, right, shift) -> {
			p.closeContainer();
			run(p, command);
		};
	}

	static void run(ServerPlayer p, String command) {
		p.level().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack(), command);
	}

	static ItemStack icon(Item item, String name, String... lore) { return icon(item, ChatFormatting.GREEN, name, lore); }

	static ItemStack icon(Item item, ChatFormatting color, String name, String... lore) {
		ItemStack stack = new ItemStack(item);
		stack.set(DataComponents.CUSTOM_NAME, text(name, color));
		stack.set(DataComponents.LORE, new ItemLore(Stream.of(lore).map(l -> text(l, ChatFormatting.GRAY)).toList()));
		return stack;
	}

	private static Component text(String text, ChatFormatting color) {
		return Component.literal(text).withStyle(s -> s.withColor(color).withItalic(false));
	}

	private boolean paged() { return buttons.size() > 54; }

	private Button at(int slot) {
		int i = paged() ? page * PAGE + slot : slot;
		return paged() && slot >= PAGE || i >= buttons.size() ? null : buttons.get(i);
	}

	private void fill(List<Button> now) {
		buttons = now;
		page = paged() ? Math.min(page, (buttons.size() - 1) / PAGE) : 0; // список мог стать короче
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
		boolean shift = input == ContainerInput.QUICK_MOVE;
		if (!shift && input != ContainerInput.PICKUP || slot < 0 || !(who instanceof ServerPlayer p)) return;
		ItemStack item = slots.get(slot).getItem();
		if (item.isEmpty()) return;
		boolean own = slot >= getContainer().getContainerSize();
		Button b = own ? null : at(slot);
		try {
			if (own) {
				if (pick != null) pick.accept(p, item.getItem());
			} else if (b == null) page += slot == NEXT ? 1 : -1; // стрелка листания
			else b.action.run(p, mouse == 1, shift);
		} catch (UncheckedIOException e) {
			p.sendSystemMessage(text("Не удалось сохранить на диск", ChatFormatting.RED));
			Store.LOG.error("Не удалось сохранить", e);
		}
		if (p.containerMenu != this) return;
		List<Button> now = source.get();
		if (rows(now) > getRowCount()) open(p, title, source, pick); // список вырос и в это окно не помещается
		else fill(now);
	}

	@Override public ItemStack quickMoveStack(Player who, int slot) { return ItemStack.EMPTY; }
}
