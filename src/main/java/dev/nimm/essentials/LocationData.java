package dev.nimm.essentials;

import net.minecraft.server.level.ServerPlayer;

public record LocationData(String dimension, double x, double y, double z, float yaw, float pitch) {
    public static LocationData capture(ServerPlayer player) {
        return new LocationData(player.level().dimension().location().toString(),
            player.getX(), player.getY(), player.getZ(), player.getYRot(), player.getXRot());
    }

    public boolean valid() {
        return dimension != null && !dimension.isBlank()
            && Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
            && Float.isFinite(yaw) && Float.isFinite(pitch);
    }
}
