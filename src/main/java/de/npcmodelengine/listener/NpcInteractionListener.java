package de.npcmodelengine.listener;

import de.npcmodelengine.service.NpcActionExecutor;
import de.npcmodelengine.service.NpcService;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;

public final class NpcInteractionListener implements Listener {
    private final NpcService npcService;
    private final NpcActionExecutor actionExecutor;
    private final Map<String, Long> recentInteractions = new HashMap<>();

    public NpcInteractionListener(NpcService npcService, NpcActionExecutor actionExecutor) {
        this.npcService = npcService;
        this.actionExecutor = actionExecutor;
    }

    @EventHandler(ignoreCancelled = true)
    public void onRightClickAt(PlayerInteractAtEntityEvent event) {
        interact(event.getPlayer(), event.getRightClicked(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onRightClick(PlayerInteractEntityEvent event) {
        interact(event.getPlayer(), event.getRightClicked(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (npcService.isNpc(event.getEntity())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onArmorStandManipulate(PlayerArmorStandManipulateEvent event) {
        if (npcService.isNpc(event.getRightClicked())) {
            event.setCancelled(true);
        }
    }

    private void interact(Player player, Entity entity, Cancellable event) {
        npcService.byEntity(entity).ifPresent(npc -> {
            event.setCancelled(true);
            // Pro NPC-ID statt pro Entity-UUID, da NPC-Entities beim Chunk-Laden neu gespawnt werden.
            String key = player.getUniqueId() + ":" + npc.id();
            long now = System.currentTimeMillis();
            long prior = recentInteractions.getOrDefault(key, 0L);
            if (now - prior >= 150L) {
                recentInteractions.put(key, now);
                actionExecutor.execute(player, npc);
            }
        });
    }
}
