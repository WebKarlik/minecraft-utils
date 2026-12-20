package utilsfabric.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import utilsfabric.Console;

import java.io.BufferedReader;
import java.io.IOException;

/** Поток, читающий консоль сервера. */
@Mixin(targets = "net.minecraft.server.dedicated.DedicatedServer$1")
public class ConsoleMixin {
	@Redirect(method = "run", at = @At(value = "INVOKE", target = "Ljava/io/BufferedReader;readLine()Ljava/lang/String;"))
	private String utilsfabric$readLine(BufferedReader reader) throws IOException {
		return Console.readLine(reader);
	}
}
