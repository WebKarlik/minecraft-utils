package utilsfabric.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import utilsfabric.Afk;
import utilsfabric.UtilsFabric;

/** Имя в табе: "Ник 42ms 0%", у отошедших ещё и "AFK". */
@Mixin(ServerPlayer.class)
public class TabNameMixin {
	@Inject(method = "getTabListDisplayName", at = @At("RETURN"), cancellable = true)
	private void utilsfabric$tabName(CallbackInfoReturnable<Component> cir) {
		ServerPlayer self = (ServerPlayer) (Object) this;
		if (self.connection == null || !UtilsFabric.renames(self)) return;
		var name = Component.empty().append(cir.getReturnValue() != null ? cir.getReturnValue() : self.getDisplayName());
		if (UtilsFabric.tabStats()) name.append(UtilsFabric.label(self));
		if (Afk.is(self)) name.append(UtilsFabric.AFK);
		cir.setReturnValue(name);
	}
}
