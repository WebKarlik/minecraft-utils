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
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

import static net.minecraft.commands.Commands.literal;
import static utilsfabric.Config.CONFIG;

/** /rtp — случайное место в обычном мире. */
class Rtp {
	private static final int TRIES = 10, TIMEOUT_TICKS = 60 * 20;
	/** Проверяемая точка и загрузка её чанка. */
	private static class Search { BlockPos at; CompletableFuture<?> chunk; int tries, ticks; }
	private static final Map<UUID, Search> SEARCHING = new HashMap<>();
	/** Найдено, но телепорт сорвался: повторный /rtp не создаёт новые чанки. */
	private static final Map<UUID, Place> FOUND = new HashMap<>();
	private static final Map<UUID, Long> USED = new HashMap<>();

	static void register(CommandDispatcher<CommandSourceStack> d) {
		d.register(literal("rtp").executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			UUID id = p.getUUID();
			Long used = USED.get(id);
			long wait = used == null ? 0 : CONFIG.rtpCooldownSeconds - (System.nanoTime() - used) / 1_000_000_000L;
			if (wait > 0) return UtilsFabric.fail(c.getSource(), "Снова можно через " + wait + " с");
			if (FOUND.containsKey(id)) return go(p);
			if (SEARCHING.putIfAbsent(id, new Search()) != null) return UtilsFabric.fail(c.getSource(), "Место уже ищется");
			p.sendSystemMessage(Component.literal("Ищу место…").withStyle(ChatFormatting.YELLOW));
			return 1;
		}));
	}

	private static int go(ServerPlayer p) {
		UUID id = p.getUUID();
		Place place = FOUND.get(id);
		return Teleports.start(p, () -> {
			FOUND.remove(id);
			USED.put(id, System.nanoTime());
			return place;
		}, "Вы в случайном месте: " + (int) Math.floor(place.x()) + " " + (int) place.y() + " " + (int) Math.floor(place.z()) + ". Вернуться: /back");
	}

	/** Каждый тик. Не в обработчике загрузки чанка: телепорт оттуда останавливает генерацию мира. */
	static void tick(MinecraftServer server) {
		ServerLevel level = server.overworld();
		for (var e : List.copyOf(SEARCHING.entrySet())) {
			Search s = e.getValue();
			boolean late = ++s.ticks > TIMEOUT_TICKS;
			if (s.chunk != null && !s.chunk.isDone() && !late) continue;
			ChunkAccess chunk = s.at == null ? null : level.getChunkSource().getChunkNow(s.at.getX() >> 4, s.at.getZ() >> 4);
			Place place = chunk == null ? null : safe(chunk, s.at);
			s.at = place != null || late || s.tries++ >= TRIES ? null : point(level);
			if (s.at == null) finish(server, e.getKey(), place);
			// PORTAL держит чанк загруженным 15 секунд; обычный запрос живёт один тик, и генерация обрывается
			else s.chunk = level.getChunkSource().addTicketAndLoadWithRadius(TicketType.PORTAL, ChunkPos.containing(s.at), 0);
		}
	}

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

	/** Твёрдая земля под ногами и два свободных блока над ней, иначе null. */
	private static Place safe(ChunkAccess chunk, BlockPos at) {
		BlockPos ground = at.atY(chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()));
		if (ground.getY() < at.getY() - 1) return null; // ниже уровня моря: дно провала или пещера
		var state = chunk.getBlockState(ground);
		if (!state.isFaceSturdy(chunk, ground, Direction.UP) || state.is(Blocks.MAGMA_BLOCK)) return null;
		for (BlockPos body : List.of(ground.above(), ground.above(2))) {
			var b = chunk.getBlockState(body);
			if (!b.getFluidState().isEmpty() || !b.getCollisionShape(chunk, body).isEmpty()) return null;
		}
		return new Place("minecraft:overworld", at.getX() + 0.5, ground.getY() + 1, at.getZ() + 0.5, 0, 0);
	}
}
