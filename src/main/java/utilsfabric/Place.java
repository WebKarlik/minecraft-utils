package utilsfabric;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;

/** Место в мире: точка дома, варп, место смерти. */
record Place(String dim, double x, double y, double z, float yaw, float pitch, String icon, Map<UUID, String> shared) {
	Place(String dim, double x, double y, double z, float yaw, float pitch) { this(dim, x, y, z, yaw, pitch, null, null); }

	/** icon — значок в меню, id предмета, null — обычный; shared — кому открыта точка дома: id и ник, может быть null. */
	Place with(String icon, Map<UUID, String> shared) { return new Place(dim, x, y, z, yaw, pitch, icon, shared); }

	Map<UUID, String> guests() { return shared == null ? Map.of() : shared; }

	static Place of(ServerPlayer p) {
		return new Place(p.level().dimension().identifier().toString(), p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot());
	}

	/** null, если измерения больше нет. */
	ServerLevel level(MinecraftServer server) {
		return server.getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
	}
}
