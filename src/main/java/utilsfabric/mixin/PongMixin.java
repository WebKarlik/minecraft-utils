package utilsfabric.mixin;

import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import utilsfabric.UtilsFabric;

@Mixin(ServerCommonPacketListenerImpl.class)
public class PongMixin {
	@Inject(method = "handlePong", at = @At("HEAD"))
	private void utilsfabric$pong(ServerboundPongPacket packet, CallbackInfo ci) {
		if ((Object) this instanceof ServerGamePacketListenerImpl game)
			UtilsFabric.onPong(game.player, packet.getId());
	}
}
