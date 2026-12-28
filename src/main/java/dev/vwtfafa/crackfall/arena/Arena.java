package dev.vwtfafa.crackfall.arena;

import java.util.Objects;
import org.bukkit.Location;
import org.bukkit.World;
import org.jspecify.annotations.Nullable;

public record Arena(
        String name,
        String worldName,
        int minX,
        int minY,
        int minZ,
        int maxX,
        int maxY,
        int maxZ,
        @Nullable Location spawn) {
    public boolean contains(Location location) {
        if (location.getWorld() == null || !Objects.equals(location.getWorld().getName(), worldName)) {
            return false;
        }

        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public boolean containsBlock(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    public Location[] corners(World world) {
        return new Location[] {new Location(world, minX, minY, minZ), new Location(world, maxX, maxY, maxZ)};
    }

    public Location effectiveSpawn(World world) {
        if (spawn != null) {
            Location copy = spawn.clone();
            copy.setWorld(world);
            return copy;
        }
        return new Location(
                world,
                (minX + maxX) / 2.0 + 0.5,
                maxY + 1.0,
                (minZ + maxZ) / 2.0 + 0.5,
                world.getSpawnLocation().getYaw(),
                0.0f);
    }

    public Location centerBottom(World world) {
        return new Location(world, (minX + maxX) / 2.0 + 0.5, minY, (minZ + maxZ) / 2.0 + 0.5);
    }

    public Arena withSpawn(Location newSpawn) {
        return new Arena(name, worldName, minX, minY, minZ, maxX, maxY, maxZ, newSpawn.clone());
    }
}
