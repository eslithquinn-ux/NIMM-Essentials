package dev.nimm.essentials;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

public record LocationData(String dimension, double x, double y, double z, float yaw, float pitch) {
    public static LocationData capture(ServerPlayer player) {
        return new LocationData(player.level().dimension().location().toString(),
            player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
    }

    public boolean valid() {
        return dimension != null && dimension.contains(":") && ResourceLocation.tryParse(dimension) != null
            && Math.abs(x) < 30_000_000 && Math.abs(z) < 30_000_000 && Math.abs(y) < 20_000_000
            && Float.isFinite(yaw) && Float.isFinite(pitch);
    }

    boolean moved(LocationData other) {
        return !dimension.equals(other.dimension) || Math.abs(x - other.x) > 0.001
            || Math.abs(y - other.y) > 0.001 || Math.abs(z - other.z) > 0.001;
    }
}
