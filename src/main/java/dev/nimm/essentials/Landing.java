package dev.nimm.essentials;

import java.util.UUID;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Pose;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

import static dev.nimm.essentials.Travel.require;

final class Landing {
    // All tickets are explicitly removed and also expire if a job is interrupted.
    private static final TicketType<UUID> TICKET = TicketType.create("nimm_essentials:landing",UUID::compareTo,240);
    private final ServerLevel level;
    private final ChunkPos chunk;
    private final UUID owner;
    private final int radius;
    final long deadline;

    Landing(ServerLevel level,LocationData pos,UUID owner,long tick) {
        this.level = level;
        this.owner = owner;
        this.chunk = new ChunkPos(block(pos));
        this.deadline = tick + 200;
        radius = radius(block(pos));
        level.getChunkSource().addRegionTicket(TICKET,chunk,radius,owner);
    }

    void release() {
        level.getChunkSource().removeRegionTicket(TICKET,chunk,radius,owner);
    }

    boolean ready(ServerLevel current) {
        require(current == level,"missing");
        return loaded(level,chunk,radius);
    }

    private static int radius(BlockPos pos) {
        return (pos.getX() & 15) < 2 || (pos.getX() & 15) > 13 ||
            (pos.getZ() & 15) < 2 || (pos.getZ() & 15) > 13 ? 1 : 0;
    }

    private static boolean loaded(ServerLevel level,ChunkPos chunk,int radius) {
        for (int x=-radius; x<=radius; x++) for (int z=-radius; z<=radius; z++)
            if (level.getChunkSource().getChunkNow(chunk.x+x,chunk.z+z) == null) return false;
        return true;
    }

    static BlockPos block(LocationData pos) { return BlockPos.containing(pos.x(),pos.y(),pos.z()); }

    static ServerLevel level(MinecraftServer server,String dim) {
        var key = ResourceKey.create(Registries.DIMENSION,ResourceLocation.parse(dim));
        var level = server.getLevel(key);
        require(level != null,"missing");
        return level;
    }

    static LocationData random(Settings s,RandomGenerator rng) {
        double angle = rng.nextDouble()*2*Math.PI;
        double min = (double)s.rtpMin*s.rtpMin, max = (double)s.rtpMax*s.rtpMax;
        double distance = Math.sqrt(min+rng.nextDouble()*(max-min));
        return new LocationData(s.rtpDimension,Math.floor(Math.cos(angle)*distance)+0.5,0,
            Math.floor(Math.sin(angle)*distance)+0.5,0,0);
    }

    static boolean inRadius(Settings s,LocationData pos) {
        double r = pos.x()*pos.x()+pos.z()*pos.z();
        return r >= (double)s.rtpMin*s.rtpMin && r <= (double)s.rtpMax*s.rtpMax;
    }

    static AABB bounds(LocationData loc) {
        return new AABB(loc.x()-.31,loc.y(),loc.z()-.31,loc.x()+.31,loc.y()+1.81,loc.z()+.31);
    }

    static void checkColumn(Hooks hooks,ServerPlayer p,ServerLevel level,LocationData loc) {
        var box = bounds(loc);
        require(loc.valid() && level.getWorldBorder().isWithinBounds(box),"unsafe");
        for (int x=(int)Math.floor(box.minX)>>4; x<=((int)Math.floor(box.maxX)>>4); x++)
            for (int z=(int)Math.floor(box.minZ)>>4; z<=((int)Math.floor(box.maxZ)>>4); z++)
                require(hooks.access(p,level.dimension().location(),x,z),"claim");
    }

    LocationData surface(LocationData loc) {
        var pos = block(loc);
        var loaded = level.getChunkSource().getChunkNow(chunk.x,chunk.z);
        require(loaded != null && !level.dimensionType().hasCeiling(),"unsafe");
        int y = loaded.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,pos.getX()&15,pos.getZ()&15)+1;
        return new LocationData(loc.dimension(),loc.x(),y,loc.z(),loc.yaw(),loc.pitch());
    }

    private static boolean hazard(BlockState b) {
        return !b.getFluidState().isEmpty() || b.is(BlockTags.FIRE) || b.is(Blocks.MAGMA_BLOCK)
            || b.is(Blocks.CAMPFIRE) || b.is(Blocks.SOUL_CAMPFIRE) || b.is(Blocks.CACTUS)
            || b.is(Blocks.POWDER_SNOW) || b.is(Blocks.SWEET_BERRY_BUSH) || b.is(Blocks.WITHER_ROSE)
            || b.is(Blocks.NETHER_PORTAL) || b.is(Blocks.END_GATEWAY) || b.is(Blocks.END_PORTAL)
            || b.is(Blocks.POINTED_DRIPSTONE) || b.is(Blocks.COBWEB);
    }

    // Only called on the server thread after all intersecting chunks are immediately available.
    static boolean safe(ServerPlayer player,ServerLevel level,LocationData loc) {
        var foot = block(loc);
        if (!loaded(level,new ChunkPos(foot),radius(foot))) return false;
        var body = player.getDimensions(Pose.STANDING);
        if (body.width() > .62 || body.height() > 1.81) return false;
        var box = bounds(loc);
        if (box.minY <= level.getMinBuildHeight() || box.maxY >= level.getMaxBuildHeight()
            || !level.getWorldBorder().isWithinBounds(box) || !level.noCollision(player,box)) return false;
        var floor = BlockPos.containing(loc.x(),loc.y()-.001,loc.z());
        var support = level.getBlockState(floor);
        var shape = support.getCollisionShape(level,floor);
        if (shape.isEmpty() || !shape.bounds().contains(loc.x()-floor.getX(),loc.y()-floor.getY()-.001,loc.z()-floor.getZ())
            || !shape.toAabbs().stream().anyMatch(a -> a.contains(loc.x()-floor.getX(),loc.y()-floor.getY()-.001,loc.z()-floor.getZ()))) return false;
        for (BlockPos b : BlockPos.betweenClosed(foot.offset(-1,-1,-1),foot.offset(1,2,1))) {
            if (hazard(level.getBlockState(b))) return false;
        }
        return true;
    }
}
