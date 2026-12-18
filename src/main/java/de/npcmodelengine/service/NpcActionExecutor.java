package de.npcmodelengine.service;

import de.npcmodelengine.model.NpcAction;
import de.npcmodelengine.model.NpcDefinition;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

public final class NpcActionExecutor {
    private final VelocityMessenger velocity;

    public NpcActionExecutor(VelocityMessenger velocity) {
        this.velocity = velocity;
    }

    public void execute(Player player, NpcDefinition npc) {
        for (NpcAction action : npc.actions()) {
            switch (action.type()) {
                case SERVER -> velocity.connect(player, action.payload());
                case PLAYER -> player.performCommand(expand(action.payload(), player, npc));
                case CONSOLE -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), expand(action.payload(), player, npc));
            }
        }
    }

    private String expand(String rawCommand, Player player, NpcDefinition npc) {
        String command = rawCommand.startsWith("/") ? rawCommand.substring(1) : rawCommand;
        return command
                .replace("%player%", player.getName())
                .replace("%uuid%", player.getUniqueId().toString())
                .replace("%npc%", npc.id());
    }
}
