package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

import static utilsfabric.Config.CONFIG;

/** /rtp — случайное место в обычном мире. */
class Rtp {
	private static final int TRIES = 10, TIMEOUT_TICKS = 60 * 20, STOCK = 3, REST_TICKS = 10 * 20;
	/** Проверяемая точка и загрузка её чанка. */
	private static class Search { BlockPos at; CompletableFuture<?> chunk; int tries, ticks; Place found; }
	private static final Map<UUID, Search> SEARCHING = new HashMap<>();
	/** Найдено, но телепорт сорвался: повторный /rtp не создаёт новые чанки. */
	private static final Map<UUID, Place> FOUND = new HashMap<>();
	private static final Map<UUID, Long> USED = new HashMap<>();
	/** Запас: проверенные точки, найденные заранее, чтобы /rtp не ждал создания мира. */
	private static final Deque<BlockPos> READY = new ArrayDeque<>();
	private static Search spare;
	private static int rest = REST_TICKS;

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(UtilsFabric.command("rtp", () -> CONFIG.rtp).executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			UUID id = p.getUUID();
			Long used = USED.get(id);
			long wait = used == null ? 0 : left(used);
			if (wait > 0) return UtilsFabric.fail(c.getSource(), "Снова можно через " + wait + " с");
			if (FOUND.containsKey(id)) return go(p);
			if (SEARCHING.putIfAbsent(id, new Search()) != null) return UtilsFabric.fail(c.getSource(), "Место уже ищется");
			Teleports.cancel(p, "вы выбрали /rtp");
			if (READY.isEmpty()) p.sendSystemMessage(Component.literal("Ищу место…").withStyle(ChatFormatting.YELLOW));
			return 1;
		}));
	}

	private static int go(ServerPlayer p) {
		UUID id = p.getUUID();
		Place place = FOUND.get(id);
		return Teleports.start(p, () -> place, "Вы в случайном месте: " + (int) Math.floor(place.x()) + " " + (int) place.y() + " " + (int) Math.floor(place.z()) + ". Вернуться: /back", () -> {
			FOUND.remove(id);
			USED.put(id, System.nanoTime()); // пауза только за удачный телепорт
		});
	}

	/** Каждый тик. Не в обработчике загрузки чанка: телепорт оттуда останавливает генерацию мира. */
	static void tick(MinecraftServer server) {
		if (!CONFIG.rtp) return;
		ServerLevel level = server.overworld();
		for (var e : List.copyOf(SEARCHING.entrySet()))
			if (step(level, e.getValue())) finish(server, e.getKey(), e.getValue().found);
		if (!SEARCHING.isEmpty()) rest = REST_TICKS; // сначала игроки, запас пополняем после них
		else if (READY.size() < STOCK && --rest <= 0) {
			if (spare == null) spare = new Search();
			if (!step(level, spare)) return;
			if (spare.found != null) READY.add(spare.at);
			rest = spare.found != null ? REST_TICKS : Integer.MAX_VALUE; // не нашлось: ждём следующего /rtp, чтобы не создавать чанки зря
			spare = null;
		}
	}

	/** Шаг поиска, true — закончен. Место из запаса проверяется заново: там могли что-то построить. */
	private static boolean step(ServerLevel level, Search s) {
		boolean late = ++s.ticks > TIMEOUT_TICKS;
		if (s.chunk != null && !s.chunk.isDone() && !late) return false;
		ChunkAccess chunk = s.at == null ? null : level.getChunkSource().getChunkNow(s.at.getX() >> 4, s.at.getZ() >> 4);
		s.found = chunk == null ? null : safe(chunk, s.at);
		if (s.found != null || late || s.tries++ >= TRIES) return true;
		s.at = s == spare || READY.isEmpty() ? point(level) : READY.poll();
		if (s.at == null) return true;
		// PORTAL держит чанк загруженным 15 секунд; обычный запрос живёт один тик, и генерация обрывается
		s.chunk = level.getChunkSource().addTicketAndLoadWithRadius(TicketType.PORTAL, ChunkPos.containing(s.at), 0);
		return false;
	}

	/** Изменилось расстояние или /rtp выключили: прежние места не годятся, начатые поиски идут заново. Паузы остаются. */
	static void reset(MinecraftServer server) {
		READY.clear();
		FOUND.clear();
		spare = null;
		rest = REST_TICKS;
		Teleports.cancelRtp(server, CONFIG.rtp ? "изменились настройки /rtp, повторите команду" : "/rtp выключен");
		if (CONFIG.rtp) SEARCHING.replaceAll((id, old) -> new Search());
		else for (UUID id : List.copyOf(SEARCHING.keySet())) {
			SEARCHING.remove(id);
			ServerPlayer p = server.getPlayerList().getPlayer(id);
			if (p != null) p.sendSystemMessage(Component.literal("Поиск места отменён: /rtp выключен").withStyle(ChatFormatting.RED));
		}
	}

	/** Погиб: поиск отменяется, иначе игрока внезапно перенесёт после возрождения. Уже найденное место остаётся для следующего /rtp. */
	static void died(UUID id) { SEARCHING.remove(id); }

	/** Игрок выбрал другой телепорт. */
	static void cancel(ServerPlayer p) {
		if (SEARCHING.remove(p.getUUID()) != null) p.sendSystemMessage(Component.literal("Поиск места для /rtp отменён").withStyle(ChatFormatting.YELLOW));
	}

	/** Вышел: пауза остаётся, чтобы её нельзя было обойти перезаходом, истёкшие удаляются. */
	static void forget(UUID id) {
		SEARCHING.remove(id);
		FOUND.remove(id);
		USED.values().removeIf(used -> left(used) <= 0);
	}

	/** Сервер остановлен. */
	static void clear() {
		SEARCHING.clear();
		FOUND.clear();
		USED.clear();
		READY.clear();
		spare = null;
		rest = REST_TICKS;
	}

	/** Сколько секунд осталось до следующего /rtp. */
	private static long left(long used) { return CONFIG.rtpCooldownSeconds - (System.nanoTime() - used) / 1_000_000_000L; }

	private static void finish(MinecraftServer server, UUID id, Place place) {
		SEARCHING.remove(id);
		ServerPlayer p = server.getPlayerList().getPlayer(id);
		if (p == null) return;
		if (place == null) {
			p.sendSystemMessage(Component.literal("Подходящее место не нашлось, попробуйте ещё раз").withStyle(ChatFormatting.RED));
			return;
		}
		FOUND.put(id, place);
		go(p);
	}

	/** Точка на нужном расстоянии от спавна, не в океане и внутри границы мира. */
	private static BlockPos point(ServerLevel level) {
		BlockPos spawn = level.getServer().getRespawnData().pos();
		var random = ThreadLocalRandom.current();
		for (int i = 0; i < 50; i++) {
			double angle = random.nextDouble(Math.PI * 2);
			double far = random.nextDouble(CONFIG.rtpMinDistance, Math.max(CONFIG.rtpMaxDistance, CONFIG.rtpMinDistance + 1));
			int x = spawn.getX() + (int) (Math.cos(angle) * far), z = spawn.getZ() + (int) (Math.sin(angle) * far);
			BlockPos at = new BlockPos(x, level.getSeaLevel(), z);
			var biome = level.getUncachedBiome(x, at.getY(), z);
			if (level.getWorldBorder().isWithinBounds(at) && !biome.is(BiomeTags.IS_OCEAN) && !biome.is(BiomeTags.IS_RIVER)) return at;
		}
		return null;
	}

	/** Сквозь эти блоки можно пройти, но они ранят. */
	private static final Set<Block> HARMFUL = Set.of(Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.SWEET_BERRY_BUSH, Blocks.POWDER_SNOW, Blocks.WITHER_ROSE);

	/** Твёрдая земля под ногами и два свободных безопасных блока над ней, иначе null. */
	private static Place safe(ChunkAccess chunk, BlockPos at) {
		BlockPos ground = at.atY(chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()));
		if (ground.getY() < at.getY() - 1) return null; // ниже уровня моря: дно провала или пещера
		var state = chunk.getBlockState(ground);
		if (!state.isFaceSturdy(chunk, ground, Direction.UP) || state.is(Blocks.MAGMA_BLOCK)) return null;
		for (BlockPos body : List.of(ground.above(), ground.above(2))) {
			var b = chunk.getBlockState(body);
			if (HARMFUL.contains(b.getBlock()) || !b.getFluidState().isEmpty() || !b.getCollisionShape(chunk, body).isEmpty()) return null;
		}
		return new Place("minecraft:overworld", at.getX() + 0.5, ground.getY() + 1, at.getZ() + 0.5, 0, 0);
	}
}
