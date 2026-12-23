package utilsfabric.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FarmlandBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import utilsfabric.Protect;

/** Грядки не вытаптываются ни игроками, ни мобами; урон от падения остаётся. */
@Mixin(FarmlandBlock.class)
public class FarmlandMixin {
	@WrapWithCondition(method = "fallOn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/FarmlandBlock;turnToBaseBlock(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"))
	private boolean utilsfabric$keep(FarmlandBlock self, Entity who, BlockState state, Level level, BlockPos pos) {
		return !Protect.farmland();
	}
}
