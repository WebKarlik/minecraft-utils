package utilsfabric;

import com.mojang.brigadier.CommandDispatcher;
import net.fabricmc.fabric.api.event.player.PlayerPickItemEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.EnderChestBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static net.minecraft.commands.Commands.literal;
import static utilsfabric.Config.CONFIG;

/** Сортировка: /sort — сундук, на который смотрит игрок, а если не смотрит — его инвентарь; СКМ — закрытый сундук. */
class Sort {
	static void register(CommandDispatcher<CommandSourceStack> d) {
		if (CONFIG.sort) d.register(literal("sort").executes(c -> {
			ServerPlayer p = c.getSource().getPlayerOrException();
			if (p.isSpectator()) return 0;
			Component answer = p.pick(p.blockInteractionRange(), 1, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
					? chest(p, hit.getBlockPos()) : null;
			if (answer == null) // без быстрой панели и брони
				answer = sort(p.getInventory(), Inventory.SELECTION_SIZE, Inventory.INVENTORY_SIZE, "Инвентарь отсортирован");
			p.sendSystemMessage(answer);
			return 1;
		}));
	}

	/** СКМ по сундуку. В творческом режиме остаётся обычный выбор блока. */
	static void registerClick() {
		if (CONFIG.sort) PlayerPickItemEvents.BLOCK.register((p, pos, state, includeData) -> {
			Component answer = p.isSpectator() || p.hasInfiniteMaterials() ? null : chest(p, pos);
			if (answer == null) return null; // не сундук: обычный СКМ
			p.sendOverlayMessage(answer);
			return ItemStack.EMPTY;
		});
	}

	/** Сортирует сундук и возвращает ответ игроку, null — если это не сундук. */
	private static Component chest(ServerPlayer p, BlockPos pos) {
		var level = p.level();
		var state = level.getBlockState(pos);
		Container box;
		if (state.getBlock() instanceof EnderChestBlock) {
			box = p.getEnderChestInventory();
		} else if (level.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity be && be.getContainerSize() >= 27) {
			box = state.getBlock() instanceof ChestBlock chest ? ChestBlock.getContainer(chest, state, level, pos, false) : be;
			boolean twin = state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
			if (box == null || !p.mayInteract(level, pos) || !open(p, pos) || twin && !open(p, ChestBlock.getConnectedBlockPos(pos, state)))
				return Component.literal("Этот сундук вам не открыть").withStyle(ChatFormatting.RED);
		} else return null;
		return sort(box, 0, box.getContainerSize(), "Сундук отсортирован");
	}

	/** Может ли игрок открыть эту половину; сундук из структуры заодно наполняется, как при открытии. */
	private static boolean open(ServerPlayer p, BlockPos pos) {
		if (!(p.level().getBlockEntity(pos) instanceof RandomizableContainerBlockEntity be)) return true;
		if (!be.canOpen(p)) return false;
		be.unpackLootTable(p);
		return true;
	}

	private static Component sort(Container box, int from, int to, String done) {
		List<ItemStack> kinds = new ArrayList<>(); // по одной стопке на вид, размер может быть больше обычного
		for (int i = from; i < to; i++) {
			ItemStack stack = box.getItem(i);
			if (stack.isEmpty()) continue;
			var same = kinds.stream().filter(k -> ItemStack.isSameItemSameComponents(k, stack)).findFirst();
			if (same.isPresent()) same.get().grow(stack.getCount());
			else kinds.add(stack.copy());
		}
		kinds.sort(Comparator.<ItemStack>comparingInt(k -> BuiltInRegistries.ITEM.getId(k.getItem())).thenComparing(k -> k.getHoverName().getString()));
		List<ItemStack> result = new ArrayList<>();
		for (ItemStack kind : kinds)
			for (int left = kind.getCount(), max = box.getMaxStackSize(kind); left > 0; left -= max) result.add(kind.copyWithCount(Math.min(left, max)));
		if (result.size() > to - from) // стопки были больше обычных — ничего не трогаем
			return Component.literal("Не получилось: вещи не поместятся").withStyle(ChatFormatting.RED);
		for (int i = from; i < to; i++) box.setItem(i, i - from < result.size() ? result.get(i - from) : ItemStack.EMPTY);
		box.setChanged();
		return Component.literal(done);
	}
}
