package de.npcmodelengine.service;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class VelocityMessenger {
    private static final String BUNGEECORD_CHANNEL = "BungeeCord";
    private static final String CONNECT_SUBCHANNEL = "Connect";

    private final JavaPlugin plugin;

    public VelocityMessenger(JavaPlugin plugin) {
        this.plugin = plugin;
        plugin.getServer().getMessenger().registerOutgoingPluginChannel(plugin, BUNGEECORD_CHANNEL);
    }

    public boolean connect(Player player, String targetServer) {
        if (!plugin.getConfig().getBoolean("proxy.server-switching-enabled", true)) {
            return false;
        }
        String target = targetServer == null ? "" : targetServer.trim();
        if (!target.matches("[A-Za-z0-9_.-]{1,64}")) {
            return false;
        }

        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeUTF(CONNECT_SUBCHANNEL);
            out.writeUTF(target);
            player.sendPluginMessage(plugin, BUNGEECORD_CHANNEL, bytes.toByteArray());
            return true;
        } catch (IOException e) {
            plugin.getLogger().warning("Could not encode proxy switch request: " + e.getMessage());
            return false;
        }
    }

    public void close() {
        plugin.getServer().getMessenger().unregisterOutgoingPluginChannel(plugin, BUNGEECORD_CHANNEL);
    }
}
