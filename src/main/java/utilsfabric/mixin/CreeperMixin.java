package utilsfabric.mixin;

import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import utilsfabric.Protect;

/** Взрыв крипера ранит, но не ломает блоки. */
@Mixin(Creeper.class)
public class CreeperMixin {
	@ModifyArg(method = "explodeCreeper", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;explode(Lnet/minecraft/world/entity/Entity;DDDFLnet/minecraft/world/level/Level$ExplosionInteraction;)V"))
	private Level.ExplosionInteraction utilsfabric$keepBlocks(Level.ExplosionInteraction usual) {
		return Protect.fromCreepers() ? Level.ExplosionInteraction.NONE : usual;
	}
}
