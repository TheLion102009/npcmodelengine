package de.npcmodelengine;

import de.npcmodelengine.command.NpcCommand;
import de.npcmodelengine.listener.NpcInteractionListener;
import de.npcmodelengine.listener.NpcLifecycleListener;
import de.npcmodelengine.persistence.NpcRepository;
import de.npcmodelengine.service.ModelEngineBridge;
import de.npcmodelengine.service.NpcActionExecutor;
import de.npcmodelengine.service.NpcService;
import de.npcmodelengine.service.VelocityMessenger;
import java.sql.SQLException;
import java.util.Objects;
import java.util.logging.Level;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;

public final class NPCModelEnginePlugin extends JavaPlugin {
    private NpcRepository repository;
    private NpcService npcService;
    private VelocityMessenger velocityMessenger;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (getServer().getPluginManager().getPlugin("ModelEngine") == null) {
            getLogger().severe("ModelEngine 4 was not found. NPCModelEngine is disabling itself.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        try {
            repository = new NpcRepository(this);
            repository.open();
            ModelEngineBridge modelEngine = new ModelEngineBridge(this);
            velocityMessenger = new VelocityMessenger(this);
            npcService = new NpcService(this, repository, modelEngine);
            // Vor start() registrieren, damit das Fertig-Signal von ModelEngine nicht verpasst wird.
            getServer().getPluginManager().registerEvents(new NpcLifecycleListener(this, npcService), this);
            npcService.start();

            NpcCommand command = new NpcCommand(npcService, this::reloadNpcData);
            PluginCommand npc = Objects.requireNonNull(getCommand("npc"), "Command /npc is missing from plugin.yml");
            npc.setExecutor(command);
            npc.setTabCompleter(command);
            getServer().getPluginManager().registerEvents(new NpcInteractionListener(npcService, new NpcActionExecutor(velocityMessenger)), this);
            getLogger().info("NPCModelEngine started with " + npcService.list().size() + " persistent NPC(s).");
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Could not enable NPCModelEngine", e);
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        if (npcService != null) {
            npcService.stop();
        }
        if (velocityMessenger != null) {
            velocityMessenger.close();
        }
        if (repository != null) {
            repository.close();
        }
    }

    private void reloadNpcData() {
        reloadConfig();
        try {
            npcService.reload();
        } catch (SQLException e) {
            throw new IllegalStateException("NPC-Daten konnten nicht neu geladen werden: " + e.getMessage(), e);
        }
    }
}
