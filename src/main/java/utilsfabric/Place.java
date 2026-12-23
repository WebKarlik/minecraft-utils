package utilsfabric;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Место в мире: точка дома, варп, место смерти. */
record Place(String dim, double x, double y, double z, float yaw, float pitch, String icon) {
	Place(String dim, double x, double y, double z, float yaw, float pitch) { this(dim, x, y, z, yaw, pitch, null); }

	/** Свой значок в меню: id предмета, null — обычный. */
	Place withIcon(String icon) { return new Place(dim, x, y, z, yaw, pitch, icon); }

	static Place of(ServerPlayer p) {
		return new Place(p.level().dimension().identifier().toString(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
	}

	/** null, если измерения больше нет. */
	ServerLevel level(MinecraftServer server) {
		return server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
	}
}
