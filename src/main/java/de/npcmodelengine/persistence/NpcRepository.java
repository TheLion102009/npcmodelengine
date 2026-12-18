package de.npcmodelengine.persistence;

import de.npcmodelengine.model.NpcAction;
import de.npcmodelengine.model.NpcActionType;
import de.npcmodelengine.model.NpcDefinition;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import org.bukkit.plugin.java.JavaPlugin;

public final class NpcRepository implements AutoCloseable {
    private static final String LIST_SEPARATOR = "\u001f";

    private final JavaPlugin plugin;
    private Connection connection;

    public NpcRepository(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void open() throws SQLException {
        File folder = plugin.getDataFolder();
        if (!folder.exists() && !folder.mkdirs()) {
            throw new SQLException("Could not create plugin data directory: " + folder);
        }
        try {
            Class.forName("org.sqlite.JDBC");
        } catch (ClassNotFoundException e) {
            throw new SQLException("Embedded SQLite driver is unavailable.", e);
        }

        connection = DriverManager.getConnection("jdbc:sqlite:" + new File(folder, "npcs.db").getAbsolutePath());
        try (Statement statement = connection.createStatement()) {
            statement.execute("PRAGMA foreign_keys = ON");
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS npcs (
                        id TEXT PRIMARY KEY,
                        model_id TEXT NOT NULL,
                        world_name TEXT NOT NULL,
                        x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL,
                        yaw REAL NOT NULL, pitch REAL NOT NULL,
                        display_name TEXT NOT NULL,
                        idle_animation TEXT NOT NULL,
                        random_animations TEXT NOT NULL,
                        animation_period_seconds INTEGER NOT NULL
                    )
                    """);
            statement.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS npc_actions (
                        npc_id TEXT NOT NULL,
                        position INTEGER NOT NULL,
                        action_type TEXT NOT NULL,
                        payload TEXT NOT NULL,
                        PRIMARY KEY (npc_id, position),
                        FOREIGN KEY (npc_id) REFERENCES npcs(id) ON DELETE CASCADE
                    )
                    """);
        }
    }

    public Map<String, NpcDefinition> loadAll() throws SQLException {
        ensureOpen();
        Map<String, List<NpcAction>> actions = loadActions();
        Map<String, NpcDefinition> result = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM npcs ORDER BY id");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                String id = rows.getString("id");
                result.put(id, new NpcDefinition(
                        id,
                        rows.getString("model_id"),
                        rows.getString("world_name"),
                        rows.getDouble("x"),
                        rows.getDouble("y"),
                        rows.getDouble("z"),
                        rows.getFloat("yaw"),
                        rows.getFloat("pitch"),
                        rows.getString("display_name"),
                        rows.getString("idle_animation"),
                        decodeAnimations(rows.getString("random_animations")),
                        rows.getInt("animation_period_seconds"),
                        actions.getOrDefault(id, List.of())));
            }
        }
        return result;
    }

    public void save(NpcDefinition npc) throws SQLException {
        ensureOpen();
        boolean oldAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement npcStatement = connection.prepareStatement("""
                INSERT INTO npcs(id, model_id, world_name, x, y, z, yaw, pitch, display_name, idle_animation, random_animations, animation_period_seconds)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(id) DO UPDATE SET
                  model_id=excluded.model_id, world_name=excluded.world_name, x=excluded.x, y=excluded.y, z=excluded.z,
                  yaw=excluded.yaw, pitch=excluded.pitch, display_name=excluded.display_name, idle_animation=excluded.idle_animation,
                  random_animations=excluded.random_animations, animation_period_seconds=excluded.animation_period_seconds
                """);
             PreparedStatement deleteActions = connection.prepareStatement("DELETE FROM npc_actions WHERE npc_id=?");
             PreparedStatement actionStatement = connection.prepareStatement(
                     "INSERT INTO npc_actions(npc_id, position, action_type, payload) VALUES (?, ?, ?, ?)")) {
            npcStatement.setString(1, npc.id());
            npcStatement.setString(2, npc.modelId());
            npcStatement.setString(3, npc.worldName());
            npcStatement.setDouble(4, npc.x());
            npcStatement.setDouble(5, npc.y());
            npcStatement.setDouble(6, npc.z());
            npcStatement.setFloat(7, npc.yaw());
            npcStatement.setFloat(8, npc.pitch());
            npcStatement.setString(9, npc.displayName());
            npcStatement.setString(10, npc.idleAnimation());
            npcStatement.setString(11, String.join(LIST_SEPARATOR, npc.randomAnimations()));
            npcStatement.setInt(12, npc.animationPeriodSeconds());
            npcStatement.executeUpdate();

            deleteActions.setString(1, npc.id());
            deleteActions.executeUpdate();

            for (NpcAction action : npc.actions()) {
                actionStatement.setString(1, npc.id());
                actionStatement.setInt(2, action.position());
                actionStatement.setString(3, action.type().name());
                actionStatement.setString(4, action.payload());
                actionStatement.addBatch();
            }
            actionStatement.executeBatch();
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(oldAutoCommit);
        }
    }

    public void delete(String id) throws SQLException {
        ensureOpen();
        try (PreparedStatement statement = connection.prepareStatement("DELETE FROM npcs WHERE id=?")) {
            statement.setString(1, id);
            statement.executeUpdate();
        }
    }

    private Map<String, List<NpcAction>> loadActions() throws SQLException {
        Map<String, List<NpcAction>> actions = new LinkedHashMap<>();
        try (PreparedStatement statement = connection.prepareStatement("SELECT * FROM npc_actions ORDER BY npc_id, position");
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                String id = rows.getString("npc_id");
                try {
                    actions.computeIfAbsent(id, ignored -> new ArrayList<>()).add(new NpcAction(
                            rows.getInt("position"),
                            NpcActionType.valueOf(rows.getString("action_type")),
                            rows.getString("payload")));
                } catch (IllegalArgumentException e) {
                    plugin.getLogger().log(Level.WARNING, "Ignoring invalid action for NPC " + id, e);
                }
            }
        }
        return actions;
    }

    private List<String> decodeAnimations(String stored) {
        return stored != null && !stored.isBlank() ? List.of(stored.split(LIST_SEPARATOR, -1)) : List.of();
    }

    private void ensureOpen() throws SQLException {
        if (connection == null || connection.isClosed()) {
            throw new SQLException("Repository is not open.");
        }
    }

    @Override
    public void close() {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                plugin.getLogger().log(Level.WARNING, "Could not close NPC database", e);
            }
            connection = null;
        }
    }
}
