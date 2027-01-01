package utilsfabric;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.List;
import java.util.Set;

/** Безопасно ли место для телепорта: для /rtp и /back. */
class Safety {
	private static final int REACH = 12;
	/** Сквозь эти блоки можно пройти, но они ранят. */
	private static final Set<Block> HARMFUL = Set.of(Blocks.LAVA, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.SWEET_BERRY_BUSH, Blocks.POWDER_SNOW, Blocks.WITHER_ROSE);

	/** Твёрдая земля и два свободных безопасных блока над ней. */
	static boolean stand(BlockGetter world, BlockPos ground) {
		var state = world.getBlockState(ground);
		if (!state.isFaceSturdy(world, ground, Direction.UP) || state.is(Blocks.MAGMA_BLOCK)) return false;
		for (BlockPos body : List.of(ground.above(), ground.above(2))) {
			var b = world.getBlockState(body);
			if (HARMFUL.contains(b.getBlock()) || !b.getFluidState().isEmpty() || !b.getCollisionShape(world, body).isEmpty()) return false;
		}
		return true;
	}

	/** Игрок окажется в лаве или огне либо упадёт туда или в пустоту. */
	static boolean dangerous(BlockGetter world, BlockPos feet) {
		if (HARMFUL.contains(world.getBlockState(feet.above()).getBlock())) return true;
		for (BlockPos at = feet; at.getY() >= world.getMinY(); at = at.below()) {
			var b = world.getBlockState(at);
			if (HARMFUL.contains(b.getBlock())) return true;
			if (!b.getFluidState().isEmpty() || !b.getCollisionShape(world, at).isEmpty()) return false;
		}
		return true;
	}

	/** То же место, если там безопасно, иначе ближайшее безопасное; null — рядом такого нет. */
	static Place near(ServerLevel level, Place at) {
		BlockPos feet = BlockPos.containing(at.x(), at.y(), at.z());
		if (!dangerous(level, feet)) return at;
		int top = level.getMinY() + level.dimensionType().logicalHeight(); // не на крышу Незера
		for (BlockPos p : BlockPos.withinManhattan(feet, REACH))
			if (p.getY() < top && level.getWorldBorder().isWithinBounds(p) && stand(level, p.below()))
				return new Place(at.dim(), p.getX() + 0.5, p.getY(), p.getZ() + 0.5, at.yaw(), at.pitch());
		return null;
	}
}
