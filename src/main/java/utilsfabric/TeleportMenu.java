package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import utilsfabric.Window.Button;

import java.util.*;

import static utilsfabric.Config.CONFIG;
import static utilsfabric.Window.command;
import static utilsfabric.Window.icon;

/** /menu — телепорты, верстак и мусорка, управление точками дома, ответ на запрос телепорта. */
class TeleportMenu {
	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(UtilsFabric.command("menu", () -> CONFIG.menu).executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			List<Button> all = new ArrayList<>();
			if (CONFIG.warps) all.add(button(Items.COMPASS, "Спавн", "spawn"));
			if (CONFIG.back) all.add(button(Items.RECOVERY_COMPASS, "Вернуться назад", "back"));
			if (CONFIG.rtp) all.add(button(Items.ENDER_PEARL, "Случайное место", "rtp"));
			if (CONFIG.craft) all.add(button(Items.CRAFTING_TABLE, "Верстак", "craft"));
			if (CONFIG.trash) all.add(button(Items.LAVA_BUCKET, "Мусорка: вещи исчезнут при закрытии", "trash"));
			for (var section : List.of(CONFIG.tpa ? players(p) : List.<Button>of(), CONFIG.homes ? homes(p) : List.<Button>of(), CONFIG.warps ? warps() : List.<Button>of())) {
				while (!section.isEmpty() && all.size() % 9 != 0) all.add(null); // каждый раздел с новой строки
				all.addAll(section);
			}
			return Window.open(p, "Меню", all);
		}));
	}

	static List<Button> players(ServerPlayer me) {
		return me.level().getServer().getPlayerList().getPlayers().stream().filter(p -> p != me).map(p -> {
			String name = p.getGameProfile().name();
			return new Button(head(p, "Левый клик: попроситься к игроку", "Правый клик: позвать к себе"),
					(who, right, shift) -> command((right ? "tpahere " : "tpa ") + name).run(who, right, shift));
		}).toList();
	}

	private static ItemStack head(ServerPlayer p, String... lore) {
		ItemStack head = icon(Items.PLAYER_HEAD, p.getGameProfile().name(), lore);
		head.set(DataComponents.PROFILE, ResolvableProfile.createResolved(p.getGameProfile()));
		return head;
	}

	static List<Button> warps() {
		return Warps.data.warps.entrySet().stream().map(e -> new Button(place("Варп: " + e.getKey(), e.getValue()), command("warp " + e.getKey()))).toList();
	}

	static List<Button> homes(ServerPlayer p) {
		List<Button> homes = new ArrayList<>();
		Homes.of(p).forEach((name, at) -> homes.add(new Button(place("Дом: " + name, at, "Левый клик: телепорт", "Правый клик: изменить"), (who, right, shift) -> {
			if (right) edit(who, name);
			else command("home " + name).run(who, false, shift);
		})));
		homes.add(new Button(icon(Items.NAME_TAG, "Новая точка здесь", "Со своим названием: /sethome название"), command("sethome")));
		return homes;
	}

	static int openHomes(ServerPlayer p) {
		return Window.open(p, "Точки дома (" + Homes.of(p).size() + "/" + CONFIG.maxHomes + ")", homes(p));
	}

	private static void edit(ServerPlayer p, String name) {
		Window.open(p, "Дом: " + name, Arrays.asList(
				button(Items.ENDER_PEARL, "Телепорт", "home " + name),
				new Button(icon(Items.PAINTING, "Сменить значок"), (who, right, shift) -> chooseIcon(who, name)),
				new Button(icon(Items.BARRIER, "Удалить"), (who, right, shift) -> confirmDelete(who, name)),
				null, null, null, null, null,
				new Button(icon(Items.ARROW, "Назад"), (who, right, shift) -> openHomes(who))));
	}

	private static void chooseIcon(ServerPlayer p, String name) {
		List<Button> buttons = Arrays.asList(new Button(icon(Items.GRASS_BLOCK, "Обычный значок"), (who, right, shift) -> setIcon(who, name, null)),
				null, null, null, null, null, null, null, new Button(icon(Items.ARROW, "Назад"), (who, right, shift) -> edit(who, name)));
		Window.open(p, "Нажмите на вещь в инвентаре", () -> buttons, (who, item) -> setIcon(who, name, BuiltInRegistries.ITEM.getKey(item).toString()));
	}

	private static void setIcon(ServerPlayer p, String name, String icon) {
		if (Homes.of(p).computeIfPresent(name, (n, at) -> at.withIcon(icon)) != null) Store.save(Homes.file, Homes.homes);
		openHomes(p);
	}

	private static void confirmDelete(ServerPlayer p, String name) {
		Window.open(p, "Удалить «" + name + "»?", Arrays.asList(null, null, new Button(icon(Items.BARRIER, "Да, удалить"), (who, right, shift) -> {
			Window.run(who, "delhome " + name);
			openHomes(who);
		}), null, null, null, new Button(icon(Items.ARROW, "Нет, оставить"), (who, right, shift) -> edit(who, name)), null, null));
	}

	/** Окно с ответом на запрос. Посередине, где появляется курсор, безопасная кнопка. */
	static void request(ServerPlayer to, ServerPlayer from, boolean here) {
		String name = from.getGameProfile().name();
		Window.open(to, name + (here ? " зовёт к себе" : " хочет к вам"), Arrays.asList(
				null, button(Items.EMERALD, "Принять", "tpaccept " + name), null, null,
				new Button(head(from, "Закрыли окно? Ответить можно в чате"), (p, right, shift) -> {}),
				null, null, button(Items.BARRIER, "Отклонить", "tpdeny " + name), null));
	}

	private static Button button(Item item, String name, String command) { return new Button(icon(item, name), command(command)); }

	private static ItemStack place(String name, Place at, String... hints) {
		Item usual = at.dim().equals("minecraft:the_nether") ? Items.NETHERRACK : at.dim().equals("minecraft:the_end") ? Items.END_STONE : Items.GRASS_BLOCK;
		Identifier own = at.icon() == null ? null : Identifier.tryParse(at.icon());
		List<String> lore = new ArrayList<>(List.of((int) Math.floor(at.x()) + " " + (int) Math.floor(at.y()) + " " + (int) Math.floor(at.z())));
		lore.addAll(List.of(hints));
		return icon(own == null ? usual : BuiltInRegistries.ITEM.getOptional(own).orElse(usual), name, lore.toArray(String[]::new));
	}
}
