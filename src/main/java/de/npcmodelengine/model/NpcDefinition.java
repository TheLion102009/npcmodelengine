package de.npcmodelengine.model;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.bukkit.Location;
import org.bukkit.World;

public record NpcDefinition(
        String id,
        String modelId,
        String worldName,
        double x,
        double y,
        double z,
        float yaw,
        float pitch,
        String displayName,
        String idleAnimation,
        List<String> randomAnimations,
        int animationPeriodSeconds,
        List<NpcAction> actions) {

    public NpcDefinition {
        id = requireText(id, "id").toLowerCase(Locale.ROOT);
        modelId = requireText(modelId, "modelId");
        worldName = requireText(worldName, "worldName");
        displayName = displayName == null ? "" : displayName;
        idleAnimation = requireText(idleAnimation, "idleAnimation");
        randomAnimations = List.copyOf(Objects.requireNonNull(randomAnimations, "randomAnimations"));
        actions = List.copyOf(Objects.requireNonNull(actions, "actions"));
        if (animationPeriodSeconds < 0) {
            throw new IllegalArgumentException("animationPeriodSeconds must not be negative.");
        }
    }

    public Location location(World world) {
        return new Location(world, x, y, z, yaw, pitch);
    }

    public int chunkX() {
        return Location.locToBlock(x) >> 4;
    }

    public int chunkZ() {
        return Location.locToBlock(z) >> 4;
    }

    public NpcDefinition withLocation(Location location) {
        return new NpcDefinition(id, modelId, location.getWorld().getName(), location.getX(), location.getY(), location.getZ(),
                location.getYaw(), location.getPitch(), displayName, idleAnimation, randomAnimations, animationPeriodSeconds, actions);
    }

    public NpcDefinition withDisplayName(String name) {
        return new NpcDefinition(id, modelId, worldName, x, y, z, yaw, pitch, name, idleAnimation, randomAnimations,
                animationPeriodSeconds, actions);
    }

    public NpcDefinition withIdleAnimation(String animation) {
        return new NpcDefinition(id, modelId, worldName, x, y, z, yaw, pitch, displayName, animation, randomAnimations,
                animationPeriodSeconds, actions);
    }

    public NpcDefinition withRandomAnimations(int periodSeconds, List<String> animations) {
        return new NpcDefinition(id, modelId, worldName, x, y, z, yaw, pitch, displayName, idleAnimation, animations,
                periodSeconds, actions);
    }

    public NpcDefinition withActions(List<NpcAction> updatedActions) {
        return new NpcDefinition(id, modelId, worldName, x, y, z, yaw, pitch, displayName, idleAnimation, randomAnimations,
                animationPeriodSeconds, updatedActions);
    }

    private static String requireText(String value, String name) {
        value = Objects.requireNonNull(value, name).trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " cannot be blank.");
        }
        return value;
    }
}
