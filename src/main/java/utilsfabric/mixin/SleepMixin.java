package utilsfabric.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import utilsfabric.Afk;

import java.util.List;

/** Отошедшие игроки не мешают пропустить ночь. */
@Mixin(SleepStatus.class)
public class SleepMixin {
	@ModifyVariable(method = "update", at = @At("HEAD"), argsOnly = true)
	private List<ServerPlayer> utilsfabric$withoutAfk(List<ServerPlayer> players) {
		return players.stream().filter(p -> p.isSleeping() || !Afk.is(p)).toList();
	}
}
