package utilsfabric.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import utilsfabric.Protect;

/** Эндермены не берут блоки; уже взятый поставить могут. */
@Mixin(targets = "net.minecraft.world.entity.monster.Enderman$EndermanTakeBlockGoal")
public class EndermanMixin {
	@Inject(method = "canUse", at = @At("HEAD"), cancellable = true)
	private void utilsfabric$keepBlocks(CallbackInfoReturnable<Boolean> cir) {
		if (Protect.fromEndermen()) cir.setReturnValue(false);
	}
}
