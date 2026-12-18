package de.npcmodelengine.service;

import de.npcmodelengine.model.NpcDefinition;
import de.npcmodelengine.persistence.NpcRepository;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

/**
 * NPC-Entities werden nicht in der Welt gespeichert (nicht persistent). Sie werden gespawnt, sobald
 * ModelEngine seine Modelle geladen hat und der Chunk des NPCs geladen ist, und verschwinden beim
 * Entladen des Chunks. Dadurch können sich über Neustarts oder Reloads keine doppelten NPCs ansammeln.
 */
public final class NpcService {
    private final JavaPlugin plugin;
    private final NpcRepository repository;
    private final ModelEngineBridge modelEngine;
    private final NamespacedKey npcIdKey;
    private final Map<String, NpcDefinition> definitions = new LinkedHashMap<>();
    private final Map<String, UUID> entityByNpcId = new LinkedHashMap<>();
    private final Map<UUID, String> npcIdByEntity = new LinkedHashMap<>();
    private final Map<String, Long> lastRandomAnimationAt = new LinkedHashMap<>();
    private final Set<String> missingModelWarnings = new HashSet<>();
    private BukkitTask animationTask;

    public NpcService(JavaPlugin plugin, NpcRepository repository, ModelEngineBridge modelEngine) {
        this.plugin = plugin;
        this.repository = repository;
        this.modelEngine = modelEngine;
        this.npcIdKey = new NamespacedKey(plugin, "npc-id");
    }

    public void start() throws SQLException {
        reload();
        animationTask = Bukkit.getScheduler().runTaskTimer(plugin, this::runRandomAnimations, 20L, 20L);
    }

    public void stop() {
        if (animationTask != null) {
            animationTask.cancel();
            animationTask = null;
        }
        removeAllEntities();
        definitions.clear();
        lastRandomAnimationAt.clear();
    }

    public void reload() throws SQLException {
        removeAllEntities();
        removeOrphansInLoadedWorlds();
        definitions.clear();
        definitions.putAll(repository.loadAll());
        spawnLoaded();
    }

    /**
     * Wird aufgerufen, nachdem ModelEngine seine Modelle (neu) registriert hat.
     */
    public void respawnAll() {
        removeAllEntities();
        removeOrphansInLoadedWorlds();
        spawnLoaded();
    }

    public void handleChunkLoad(Chunk chunk) {
        List<String> ids = definitions.values().stream()
                .filter(npc -> isInChunk(npc, chunk))
                .map(NpcDefinition::id)
                .toList();
        if (ids.isEmpty()) {
            return;
        }
        // Nicht direkt im ChunkLoadEvent spawnen, sondern einen Tick später.
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!chunk.isLoaded() || !modelEngine.isReady()) {
                return;
            }
            for (String id : ids) {
                NpcDefinition npc = definitions.get(id);
                if (npc != null && isInChunk(npc, chunk) && entity(id) == null) {
                    spawn(npc);
                }
            }
        });
    }

    /**
     * Entfernt NPC-Entities, die nicht von diesem Plugin verwaltet werden, z.B. von älteren Plugin-Versionen
     * in der Welt gespeicherte Rüstungsständer.
     */
    public int removeOrphans(Collection<? extends Entity> entities) {
        int removed = 0;
        for (Entity entity : entities) {
            if (!entity.isDead()
                    && entity.getPersistentDataContainer().has(npcIdKey, PersistentDataType.STRING)
                    && !npcIdByEntity.containsKey(entity.getUniqueId())) {
                modelEngine.discardSavedModel(entity);
                entity.remove();
                removed++;
            }
        }
        return removed;
    }

    public NpcDefinition create(String rawId, String modelId, Location location) throws SQLException {
        String id = normalizeId(rawId);
        if (definitions.containsKey(id)) {
            throw new IllegalArgumentException("Ein NPC mit der ID '" + id + "' existiert bereits.");
        }
        if (location.getWorld() == null) {
            throw new IllegalArgumentException("Die Welt der NPC-Position ist nicht verfügbar.");
        }
        if (!modelEngine.isReady()) {
            throw new IllegalStateException("ModelEngine lädt gerade noch seine Modelle. Versuche es gleich noch einmal.");
        }
        if (!modelEngine.hasModel(modelId)) {
            throw new IllegalArgumentException("ModelEngine kennt kein Modell mit der ID '" + modelId + "'.");
        }

        NpcDefinition definition = new NpcDefinition(id, modelId, location.getWorld().getName(), location.getX(), location.getY(),
                location.getZ(), location.getYaw(), location.getPitch(), "", "idle", List.of(), 0, List.of());
        definitions.put(id, definition);
        try {
            repository.save(definition);
            if (!spawn(definition)) {
                repository.delete(id);
                definitions.remove(id);
                throw new IllegalStateException("ModelEngine konnte das Modell '" + modelId + "' nicht anwenden. Prüfe die Model-ID und die Konsole.");
            }
            return definition;
        } catch (RuntimeException | SQLException e) {
            definitions.remove(id);
            throw e;
        }
    }

    public boolean delete(String rawId) throws SQLException {
        String id = normalizeId(rawId);
        NpcDefinition definition = definitions.remove(id);
        if (definition == null) {
            return false;
        }
        removeEntity(id);
        missingModelWarnings.remove(id);
        lastRandomAnimationAt.remove(id);
        repository.delete(id);
        return true;
    }

    public List<NpcDefinition> list() {
        return definitions.values().stream().sorted(Comparator.comparing(NpcDefinition::id)).toList();
    }

    public List<String> availableModels() {
        return modelEngine.modelIds();
    }

    public Optional<NpcDefinition> find(String rawId) {
        return Optional.ofNullable(definitions.get(normalizeId(rawId)));
    }

    public Optional<NpcDefinition> byEntity(Entity entity) {
        String id = npcIdByEntity.get(entity.getUniqueId());
        if (id == null) {
            id = entity.getPersistentDataContainer().get(npcIdKey, PersistentDataType.STRING);
        }
        return id == null ? Optional.empty() : Optional.ofNullable(definitions.get(id));
    }

    public boolean isNpc(Entity entity) {
        return byEntity(entity).isPresent();
    }

    public NpcDefinition moveTo(String rawId, Location location) throws SQLException {
        NpcDefinition current = required(rawId);
        if (location.getWorld() == null) {
            throw new IllegalArgumentException("Die Zielwelt ist nicht verfügbar.");
        }
        NpcDefinition updated = current.withLocation(location);
        definitions.put(updated.id(), updated);
        repository.save(updated);

        Entity entity = entity(updated.id());
        if (entity != null) {
            entity.teleport(location);
        } else {
            spawn(updated);
        }
        return updated;
    }

    public NpcDefinition turn(String rawId, float yaw, float pitch) throws SQLException {
        NpcDefinition current = required(rawId);
        World world = Bukkit.getWorld(current.worldName());
        if (world == null) {
            throw new IllegalStateException("Die Welt '" + current.worldName() + "' ist nicht geladen.");
        }
        Location location = current.location(world);
        location.setYaw(yaw);
        location.setPitch(Math.clamp(pitch, -90.0F, 90.0F));
        return moveTo(rawId, location);
    }

    public NpcDefinition lookAt(String rawId, Player target) throws SQLException {
        NpcDefinition current = required(rawId);
        World world = Bukkit.getWorld(current.worldName());
        if (world == null) {
            throw new IllegalStateException("Die Welt '" + current.worldName() + "' ist nicht geladen.");
        }
        Location origin = current.location(world);
        Vector direction = target.getEyeLocation().toVector().subtract(origin.toVector());
        if (direction.lengthSquared() < 1.0E-4) {
            throw new IllegalArgumentException("Der Spieler steht zu nah am NPC.");
        }
        origin.setDirection(direction);
        return moveTo(rawId, origin);
    }

    public NpcDefinition setDisplayName(String rawId, String displayName) throws SQLException {
        NpcDefinition updated = required(rawId).withDisplayName(displayName);
        saveAndApply(updated);
        Entity entity = entity(updated.id());
        if (entity != null) {
            entity.customName(displayName.isBlank() ? null : Component.text(displayName));
            entity.setCustomNameVisible(!displayName.isBlank());
        }
        return updated;
    }

    public NpcDefinition setIdleAnimation(String rawId, String animation) throws SQLException {
        NpcDefinition updated = required(rawId).withIdleAnimation(animation);
        saveAndApply(updated);
        playIdle(updated);
        return updated;
    }

    public NpcDefinition setRandomAnimations(String rawId, int seconds, List<String> animations) throws SQLException {
        if (seconds == 0) {
            animations = List.of();
        }
        if (seconds > 0 && animations.isEmpty()) {
            throw new IllegalArgumentException("Für Zufallsanimationen wird mindestens eine Animation benötigt.");
        }
        NpcDefinition updated = required(rawId).withRandomAnimations(seconds, animations);
        saveAndApply(updated);
        lastRandomAnimationAt.remove(updated.id());
        return updated;
    }

    public boolean playAnimation(String rawId, String animation, boolean loop) {
        NpcDefinition npc = required(rawId);
        Entity entity = entity(npc.id());
        if (entity == null) {
            return false;
        }
        boolean played = modelEngine.play(entity, npc.modelId(), animation, loop, fadeIn(), fadeOut(), speed());
        if (played && !loop) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                NpcDefinition fresh = definitions.get(npc.id());
                if (fresh != null) {
                    playIdle(fresh);
                }
            }, plugin.getConfig().getLong("animations.one-shot-return-delay-ticks", 40L));
        }
        return played;
    }

    public void playIdle(NpcDefinition npc) {
        Entity entity = entity(npc.id());
        if (entity != null) {
            modelEngine.play(entity, npc.modelId(), npc.idleAnimation(), true, fadeIn(), fadeOut(), speed());
        }
    }

    public void persist(NpcDefinition updated) throws SQLException {
        saveAndApply(updated);
    }

    private void saveAndApply(NpcDefinition updated) throws SQLException {
        definitions.put(updated.id(), updated);
        repository.save(updated);
    }

    private NpcDefinition required(String rawId) {
        return find(rawId).orElseThrow(() -> new IllegalArgumentException("NPC '" + normalizeId(rawId) + "' wurde nicht gefunden."));
    }

    private void spawnLoaded() {
        missingModelWarnings.clear();
        if (!modelEngine.isReady()) {
            plugin.getLogger().info("ModelEngine lädt noch seine Modelle; die NPCs werden danach gespawnt.");
            return;
        }
        for (NpcDefinition definition : definitions.values()) {
            World world = Bukkit.getWorld(definition.worldName());
            if (world == null) {
                plugin.getLogger().warning("NPC '" + definition.id() + "' wird übersprungen: Welt '" + definition.worldName() + "' ist nicht geladen.");
            } else if (world.isChunkLoaded(definition.chunkX(), definition.chunkZ())) {
                spawn(definition);
            }
        }
    }

    private boolean spawn(NpcDefinition definition) {
        World world = Bukkit.getWorld(definition.worldName());
        if (world == null) {
            plugin.getLogger().warning("NPC '" + definition.id() + "' wird übersprungen: Welt '" + definition.worldName() + "' ist nicht geladen.");
            return false;
        }
        if (!modelEngine.hasModel(definition.modelId())) {
            if (missingModelWarnings.add(definition.id())) {
                plugin.getLogger().warning("NPC '" + definition.id() + "' wird übersprungen: ModelEngine kennt das Modell '"
                        + definition.modelId() + "' nicht.");
            }
            return false;
        }

        removeEntity(definition.id());
        ArmorStand stand = world.spawn(definition.location(world), ArmorStand.class, spawned -> configureBaseEntity(spawned, definition));
        if (!modelEngine.attach(stand, definition.modelId())) {
            stand.remove();
            return false;
        }
        entityByNpcId.put(definition.id(), stand.getUniqueId());
        npcIdByEntity.put(stand.getUniqueId(), definition.id());
        playIdle(definition);
        return true;
    }

    private void configureBaseEntity(ArmorStand stand, NpcDefinition definition) {
        stand.setVisible(false);
        stand.setGravity(false);
        stand.setInvulnerable(true);
        stand.setSilent(true);
        stand.setCollidable(false);
        // Nicht in der Welt speichern; der NPC wird beim Laden des Chunks neu gespawnt.
        stand.setPersistent(false);
        stand.setMarker(false);
        stand.setCustomNameVisible(!definition.displayName().isBlank());
        if (!definition.displayName().isBlank()) {
            stand.customName(Component.text(definition.displayName()));
        }
        stand.getPersistentDataContainer().set(npcIdKey, PersistentDataType.STRING, definition.id());
    }

    private void removeAllEntities() {
        for (String id : new ArrayList<>(entityByNpcId.keySet())) {
            removeEntity(id);
        }
        entityByNpcId.clear();
        npcIdByEntity.clear();
    }

    private void removeEntity(String id) {
        UUID uuid = entityByNpcId.remove(id);
        if (uuid == null) {
            return;
        }
        npcIdByEntity.remove(uuid);
        Entity entity = Bukkit.getEntity(uuid);
        if (entity != null) {
            modelEngine.remove(entity);
            entity.remove();
        }
    }

    private void removeOrphansInLoadedWorlds() {
        int removed = 0;
        for (World world : Bukkit.getWorlds()) {
            removed += removeOrphans(world.getEntities());
        }
        if (removed > 0) {
            plugin.getLogger().info(removed + " verwaiste NPC-Entities entfernt.");
        }
    }

    private Entity entity(String id) {
        UUID uuid = entityByNpcId.get(id);
        return uuid == null ? null : Bukkit.getEntity(uuid);
    }

    private static boolean isInChunk(NpcDefinition npc, Chunk chunk) {
        return npc.chunkX() == chunk.getX()
                && npc.chunkZ() == chunk.getZ()
                && npc.worldName().equals(chunk.getWorld().getName());
    }

    private void runRandomAnimations() {
        long now = System.currentTimeMillis();
        for (NpcDefinition npc : definitions.values()) {
            if (npc.animationPeriodSeconds() <= 0 || npc.randomAnimations().isEmpty()) {
                continue;
            }
            long dueMillis = npc.animationPeriodSeconds() * 1000L;
            long last = lastRandomAnimationAt.getOrDefault(npc.id(), 0L);
            if (now - last >= dueMillis) {
                String animation = npc.randomAnimations().get(ThreadLocalRandom.current().nextInt(npc.randomAnimations().size()));
                if (playAnimation(npc.id(), animation, false)) {
                    lastRandomAnimationAt.put(npc.id(), now);
                }
            }
        }
    }

    private String normalizeId(String rawId) {
        String id = rawId == null ? "" : rawId.trim().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z0-9_-]{1,32}")) {
            throw new IllegalArgumentException("NPC-ID muss 1–32 Zeichen lang sein und darf nur a-z, 0-9, _ oder - enthalten.");
        }
        return id;
    }

    private double fadeIn() {
        return plugin.getConfig().getDouble("animations.fade-in-seconds", 0.15);
    }

    private double fadeOut() {
        return plugin.getConfig().getDouble("animations.fade-out-seconds", 0.15);
    }

    private double speed() {
        return plugin.getConfig().getDouble("animations.speed", 1.0);
    }
}
