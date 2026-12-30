package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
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
			for (var section : List.of(CONFIG.tpa ? players(p, null) : List.<Button>of(), CONFIG.homes ? homes(p) : List.<Button>of(), CONFIG.warps ? warps() : List.<Button>of())) {
				while (!section.isEmpty() && all.size() % 9 != 0) all.add(null); // каждый раздел с новой строки
				all.addAll(section);
			}
			return Window.open(p, "Меню", all);
		}));
	}

	/** here: null — левый клик /tpa, правый /tpahere; иначе любой клик делает выбранное. */
	static List<Button> players(ServerPlayer me, Boolean here) {
		String[] lore = here == null ? new String[]{"Левый клик: попроситься к игроку", "Правый клик: позвать к себе"}
				: new String[]{here ? "Нажмите, чтобы позвать к себе" : "Нажмите, чтобы попроситься к игроку"};
		return me.level().getServer().getPlayerList().getPlayers().stream().filter(p -> p != me).map(p -> {
			String name = p.getGameProfile().name();
			return new Button(head(p, lore),
					(who, right, shift) -> command(((here == null ? right : here) ? "tpahere " : "tpa ") + name).run(who, right, shift));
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
		Homes.of(p).forEach((name, at) -> homes.add(new Button(place("Дом: " + name, at, at.guests().isEmpty() ? "Видите только вы" : "Открыта: " + at.guests().size(), "Левый клик: телепорт", "Правый клик: изменить"), (who, right, shift) -> {
			if (right) edit(who, name);
			else command("home " + name).run(who, false, shift);
		})));
		homes.add(new Button(icon(Items.NAME_TAG, "Новая точка здесь", "Со своим названием: /sethome название"), command("sethome")));
		for (Homes.Ref r : Homes.openTo(p.getUUID())) homes.add(shared(p, r.owner(), r.name(), Homes.of(r.owner()).get(r.name())));
		return homes;
	}

	/** Точка, которую открыл другой игрок. */
	private static Button shared(ServerPlayer p, UUID owner, String name, Place at) {
		String from = Players.name(p.level().getServer(), owner);
		Window.Action teleport = (who, right, shift) -> {
			who.closeContainer();
			if (CONFIG.homes) Teleports.start(who, () -> Homes.shared(owner, name, who.getUUID()), "Вы телепортированы на точку «" + name + "» игрока " + from);
		};
		return new Button(place("Общий дом: " + name, at, "Хозяин: " + from, "Левый клик: телепорт", "Правый клик: убрать у себя"), (who, right, shift) -> {
			if (!right) teleport.run(who, false, shift);
			else Window.open(who, "Общий дом: " + name, Arrays.asList(
					new Button(icon(Items.ENDER_PEARL, "Телепорт"), teleport),
					new Button(icon(Items.BARRIER, "Убрать у себя", "Вернуть сможет только хозяин"), (w, r, s) -> {
						Homes.share(owner, name, w.getUUID(), null);
						openHomes(w);
					}),
					null, null, null, null, null, null, new Button(icon(Items.ARROW, "Назад"), (w, r, s) -> openHomes(w))));
		});
	}

	/** Кому открыть точку: все, кто на сервере, и те, кому она уже открыта. */
	private static List<Button> guests(ServerPlayer p, String name) {
		MinecraftServer server = p.level().getServer();
		Place at = Homes.of(p).get(name);
		Map<UUID, String> all = new LinkedHashMap<>(at == null ? Map.of() : at.guests());
		if (at != null) server.getPlayerList().getPlayers().forEach(o -> { if (o != p) all.put(o.getUUID(), o.getGameProfile().name()); });
		List<Button> buttons = new ArrayList<>();
		all.forEach((id, nick) -> {
			boolean open = at.guests().containsKey(id);
			String[] lore = {open ? "Точка открыта" : "Точка закрыта", open ? "Нажмите, чтобы закрыть" : "Нажмите, чтобы открыть"};
			ServerPlayer online = server.getPlayerList().getPlayer(id);
			ItemStack head = online != null ? head(online, lore) : icon(Items.PLAYER_HEAD, nick, lore);
			head.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, open);
			buttons.add(new Button(head, (who, right, shift) -> {
				Homes.share(who.getUUID(), name, id, open ? null : nick);
				ServerPlayer guest = server.getPlayerList().getPlayer(id);
				if (!open && guest != null && Homes.shared(who.getUUID(), name, id) != null) Homes.announce(who, name, guest);
			}));
		});
		if (all.isEmpty()) buttons.add(new Button(icon(Items.PAPER, "На сервере больше никого нет"), (who, right, shift) -> {}));
		buttons.add(new Button(icon(Items.ARROW, "Назад"), (who, right, shift) -> edit(who, name)));
		return buttons;
	}

	static int openHomes(ServerPlayer p) {
		return Window.open(p, "Точки дома (" + Homes.of(p).size() + "/" + CONFIG.maxHomes + ")", homes(p));
	}

	private static void edit(ServerPlayer p, String name) {
		if (!Homes.of(p).containsKey(name)) { // точку удалили, пока окно было открыто
			openHomes(p);
			return;
		}
		Window.open(p, "Дом: " + name, Arrays.asList(
				button(Items.ENDER_PEARL, "Телепорт", "home " + name),
				new Button(icon(Items.PAINTING, "Сменить значок"), (who, right, shift) -> chooseIcon(who, name)),
				new Button(icon(Items.BARRIER, "Удалить"), (who, right, shift) -> confirmDelete(who, name)),
				new Button(icon(Items.PLAYER_HEAD, "Поделиться", "Точка появится в /homes у выбранных игроков"), (who, right, shift) -> Window.open(who, "Кому открыть «" + name + "»", () -> guests(who, name), null)),
				null, null, null, null,
				new Button(icon(Items.ARROW, "Назад"), (who, right, shift) -> openHomes(who))));
	}

	private static void chooseIcon(ServerPlayer p, String name) {
		List<Button> buttons = Arrays.asList(new Button(icon(Items.GRASS_BLOCK, "Обычный значок"), (who, right, shift) -> setIcon(who, name, null)),
				null, null, null, null, null, null, null, new Button(icon(Items.ARROW, "Назад"), (who, right, shift) -> edit(who, name)));
		Window.open(p, "Нажмите на вещь в инвентаре", () -> buttons, (who, item) -> setIcon(who, name, BuiltInRegistries.ITEM.getKey(item).toString()));
	}

	private static void setIcon(ServerPlayer p, String name, String icon) {
		Place at = Homes.of(p).get(name);
		if (at != null) Homes.put(p.getUUID(), name, at.with(icon, at.shared()));
		openHomes(p);
	}

	private static void confirmDelete(ServerPlayer p, String name) {
		Window.open(p, "Удалить «" + name + "»?", Arrays.asList(null, null, new Button(icon(Items.BARRIER, "Да, удалить"), (who, right, shift) -> {
			Window.run(who, "delhome " + name);
			openHomes(who);
		}), null, null, null, new Button(icon(Items.ARROW, "Нет, оставить"), (who, right, shift) -> edit(who, name)), null, null));
	}

	/** Окно с ответом на запрос key («ник номер»). Посередине, где появляется курсор, безопасная кнопка. */
	static void request(ServerPlayer to, ServerPlayer from, boolean here, String key) {
		String name = from.getGameProfile().name();
		Window.open(to, name + (here ? " зовёт к себе" : " хочет к вам"), Arrays.asList(
				null, button(Items.EMERALD, "Принять", "tpaccept " + key), null, null,
				new Button(head(from, "Закрыли окно? Ответить можно в чате"), (p, right, shift) -> {}),
				null, null, button(Items.BARRIER, "Отклонить", "tpdeny " + key), null));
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
