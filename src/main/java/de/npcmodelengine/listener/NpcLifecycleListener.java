package de.npcmodelengine.listener;

import com.ticxo.modelengine.api.events.ModelRegistrationEvent;
import com.ticxo.modelengine.api.generator.ModelGenerator;
import de.npcmodelengine.service.NpcService;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

public final class NpcLifecycleListener implements Listener {
    private final JavaPlugin plugin;
    private final NpcService npcService;

    public NpcLifecycleListener(JavaPlugin plugin, NpcService npcService) {
        this.plugin = plugin;
        this.npcService = npcService;
    }

    /**
     * ModelEngine registriert seine Modelle asynchron (beim Start und bei /meg reload).
     * Ab POST_IMPORT sind alle Modelle bekannt; das Event kommt dabei nicht vom Main-Thread.
     */
    @EventHandler
    public void onModelRegistration(ModelRegistrationEvent event) {
        if (event.getPhase() == ModelGenerator.Phase.POST_IMPORT && plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, npcService::respawnAll);
        }
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        npcService.handleChunkLoad(event.getChunk());
    }

    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        npcService.removeOrphans(event.getEntities());
    }
}
