package de.npcmodelengine.service;

import com.ticxo.modelengine.api.ModelEngineAPI;
import com.ticxo.modelengine.api.model.ActiveModel;
import com.ticxo.modelengine.api.model.ModeledEntity;
import com.ticxo.modelengine.api.utils.data.io.SavedData;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.java.JavaPlugin;

public final class ModelEngineBridge {
    private final JavaPlugin plugin;

    public ModelEngineBridge(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * ModelEngine importiert seine Modelle asynchron nach dem Serverstart (und erneut bei /meg reload).
     * Solange das nicht abgeschlossen ist, schlägt jedes createActiveModel mit "Unknown model" fehl.
     */
    public boolean isReady() {
        return ModelEngineAPI.getAPI().getModelGenerator().isInitialized();
    }

    public boolean hasModel(String modelId) {
        return ModelEngineAPI.getBlueprint(modelId) != null;
    }

    public List<String> modelIds() {
        if (!isReady()) {
            return List.of();
        }
        try {
            // Die Registry ist eine unsortierte PriorityQueue und wird bei /meg reload asynchron verändert.
            return ModelEngineAPI.getAPI().getModelRegistry().getOrderedId().stream().sorted().toList();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    public boolean attach(Entity entity, String modelId) {
        try {
            ModeledEntity modeledEntity = ModelEngineAPI.createModeledEntity(entity);
            // Die NPC-Entities verwaltet dieses Plugin selbst. Würde ModelEngine das Modell im Entity speichern,
            // stellt es dieses beim nächsten Chunk-Laden auf alten Entities wieder her -> doppelte NPCs.
            modeledEntity.setSaved(false);
            ActiveModel activeModel = ModelEngineAPI.createActiveModel(modelId);
            modeledEntity.addModel(activeModel, true);
            return true;
        } catch (Throwable e) {
            plugin.getLogger().log(Level.WARNING, "Could not apply ModelEngine model '" + modelId + "' to NPC entity " + entity.getUniqueId(), e);
            remove(entity);
            return false;
        }
    }

    public boolean play(Entity entity, String modelId, String animationId, boolean loop, double fadeIn, double fadeOut, double speed) {
        Optional<ActiveModel> model = Optional.ofNullable(ModelEngineAPI.getModeledEntity(entity))
                .flatMap(modeledEntity -> modeledEntity.getModel(modelId));
        if (model.isEmpty()) {
            return false;
        }
        try {
            model.get().getAnimationHandler().playAnimation(animationId, fadeIn, fadeOut, speed, loop);
            return true;
        } catch (Throwable e) {
            plugin.getLogger().log(Level.FINE, "Could not play animation '" + animationId + "' for " + entity.getUniqueId(), e);
            return false;
        }
    }

    public void remove(Entity entity) {
        try {
            // Markiert das ModeledEntity als entfernt; ModelEngine zerstört es im nächsten Tick.
            ModelEngineAPI.removeModeledEntity(entity);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Entfernt von ModelEngine im Entity gespeicherte Modelldaten, damit ModelEngine beim Laden
     * kein Modell auf einem veralteten NPC-Entity wiederherstellt.
     */
    public void discardSavedModel(Entity entity) {
        try {
            entity.getPersistentDataContainer().remove(SavedData.DATA_KEY);
        } catch (Throwable ignored) {
        }
        remove(entity);
    }
}
