package de.npcmodelengine.command;

import de.npcmodelengine.model.NpcAction;
import de.npcmodelengine.model.NpcActionType;
import de.npcmodelengine.model.NpcDefinition;
import de.npcmodelengine.service.NpcService;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

public final class NpcCommand implements CommandExecutor, TabCompleter {
    private static final String ADMIN_PERMISSION = "npcmodelengine.admin";
    private static final String LIST_PERMISSION = "npcmodelengine.list";

    private final NpcService npcService;
    private final Runnable reloadAction;

    public NpcCommand(NpcService npcService, Runnable reloadAction) {
        this.npcService = npcService;
        this.reloadAction = reloadAction;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return true;
        }

        String subcommand = args[0].toLowerCase(Locale.ROOT);
        if (subcommand.equals("list")) {
            if (!sender.hasPermission(LIST_PERMISSION)) {
                noPermission(sender);
            } else {
                list(sender);
            }
            return true;
        }
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            noPermission(sender);
            return true;
        }

        try {
            switch (subcommand) {
                case "create" -> create(sender, args);
                case "delete" -> delete(sender, args);
                case "teleporthere" -> teleportHere(sender, args);
                case "turn" -> turn(sender, args);
                case "lookat" -> lookAt(sender, args);
                case "name" -> name(sender, args);
                case "idle" -> idle(sender, args);
                case "animate" -> animate(sender, args);
                case "random" -> random(sender, args);
                case "addcmd" -> addCommand(sender, args);
                case "delcmd" -> deleteCommand(sender, args);
                case "cmds" -> commands(sender, args);
                case "reload" -> reload(sender, args);
                default -> help(sender);
            }
        } catch (IllegalStateException | IllegalArgumentException e) {
            error(sender, e.getMessage());
        } catch (SQLException e) {
            error(sender, "Datenbankfehler: " + e.getMessage());
        } catch (Exception e) {
            error(sender, "Unerwarteter Fehler; prüfe die Serverkonsole.");
            e.printStackTrace();
        }
        return true;
    }

    private void create(CommandSender sender, String[] args) throws SQLException {
        Player player = playerOnly(sender);
        requireLength(args, 3, "/npc create <id> <modelId>");
        NpcDefinition npc = npcService.create(args[1], args[2], player.getLocation());
        success(sender, "NPC '" + npc.id() + "' mit Modell '" + npc.modelId() + "' erstellt. Idle: " + npc.idleAnimation());
    }

    private void delete(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 2, "/npc delete <id>");
        if (npcService.delete(args[1])) {
            success(sender, "NPC '" + args[1].toLowerCase(Locale.ROOT) + "' entfernt.");
        } else {
            error(sender, "NPC wurde nicht gefunden.");
        }
    }

    private void teleportHere(CommandSender sender, String[] args) throws SQLException {
        Player player = playerOnly(sender);
        requireLength(args, 2, "/npc teleporthere <id>");
        NpcDefinition updated = npcService.moveTo(args[1], player.getLocation());
        success(sender, "NPC '" + updated.id() + "' wurde an deine Position gesetzt.");
    }

    private void turn(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 3, "/npc turn <id> <yaw> [pitch]");
        float yaw = Float.parseFloat(args[2]);
        float pitch = args.length >= 4 ? Float.parseFloat(args[3]) : 0.0F;
        NpcDefinition updated = npcService.turn(args[1], yaw, pitch);
        success(sender, "NPC '" + updated.id() + "' dreht sich nun zu yaw=" + updated.yaw() + ", pitch=" + updated.pitch() + ".");
    }

    private void lookAt(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 3, "/npc lookat <id> <spieler>");
        Player target = Bukkit.getPlayerExact(args[2]);
        if (target == null) {
            throw new IllegalArgumentException("Spieler '" + args[2] + "' ist nicht online.");
        }
        NpcDefinition updated = npcService.lookAt(args[1], target);
        success(sender, "NPC '" + updated.id() + "' schaut jetzt " + target.getName() + " an.");
    }

    private void name(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 3, "/npc name <id> <text...|off>");
        String text = join(args, 2);
        NpcDefinition updated = npcService.setDisplayName(args[1], text.equalsIgnoreCase("off") ? "" : text);
        success(sender, updated.displayName().isBlank() ? "NPC-Name entfernt." : "NPC-Name gesetzt.");
    }

    private void idle(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 3, "/npc idle <id> <animation>");
        NpcDefinition updated = npcService.setIdleAnimation(args[1], args[2]);
        success(sender, "Idle-Animation von '" + updated.id() + "' ist jetzt '" + updated.idleAnimation() + "' (Loop).");
    }

    private void animate(CommandSender sender, String[] args) {
        requireLength(args, 3, "/npc animate <id> <animation> [loop]");
        boolean loop = args.length >= 4 && Boolean.parseBoolean(args[3]);
        if (npcService.playAnimation(args[1], args[2], loop)) {
            success(sender, "Animation '" + args[2] + "' wird für NPC '" + args[1] + "' abgespielt" + (loop ? " (Loop)." : "."));
        } else {
            error(sender, "Animation konnte nicht gestartet werden. Prüfe Modell, Animations-ID und Konsole.");
        }
    }

    private void random(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 4, "/npc random <id> <sekunden|0> <animation1,animation2,...>");
        int seconds = Integer.parseInt(args[2]);
        if (seconds < 0) {
            throw new IllegalArgumentException("Sekunden dürfen nicht negativ sein.");
        }
        List<String> animations = Arrays.stream(args[3].split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .toList();
        NpcDefinition updated = npcService.setRandomAnimations(args[1], seconds, animations);
        success(sender, seconds == 0
                ? "Zufallsanimationen deaktiviert."
                : "Zufallsanimationen für '" + updated.id() + "' alle " + seconds + " Sekunden gesetzt.");
    }

    private void addCommand(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 4, "/npc addcmd <id> <server|player|console> <ziel|befehl>");
        NpcActionType type = NpcActionType.parse(args[2])
                .orElseThrow(() -> new IllegalArgumentException("Typ muss server, player oder console sein."));
        NpcDefinition current = npcService.find(args[1])
                .orElseThrow(() -> new IllegalArgumentException("NPC wurde nicht gefunden."));
        List<NpcAction> actions = new ArrayList<>(current.actions());
        actions.add(new NpcAction(actions.size() + 1, type, join(args, 3)));
        npcService.persist(current.withActions(actions));
        success(sender, "Klick-Aktion #" + actions.size() + " für NPC '" + current.id() + "' hinzugefügt.");
    }

    private void deleteCommand(CommandSender sender, String[] args) throws SQLException {
        requireLength(args, 3, "/npc delcmd <id> <nummer>");
        int position = Integer.parseInt(args[2]);
        NpcDefinition current = npcService.find(args[1])
                .orElseThrow(() -> new IllegalArgumentException("NPC wurde nicht gefunden."));
        if (position < 1 || position > current.actions().size()) {
            throw new IllegalArgumentException("Ungültige Aktionsnummer.");
        }

        List<NpcAction> actions = new ArrayList<>(current.actions());
        actions.remove(position - 1);
        List<NpcAction> normalized = new ArrayList<>();
        for (int index = 0; index < actions.size(); index++) {
            NpcAction action = actions.get(index);
            normalized.add(new NpcAction(index + 1, action.type(), action.payload()));
        }
        npcService.persist(current.withActions(normalized));
        success(sender, "Klick-Aktion #" + position + " entfernt.");
    }

    private void commands(CommandSender sender, String[] args) {
        requireLength(args, 2, "/npc cmds <id>");
        NpcDefinition npc = npcService.find(args[1])
                .orElseThrow(() -> new IllegalArgumentException("NPC wurde nicht gefunden."));
        if (npc.actions().isEmpty()) {
            info(sender, "NPC '" + npc.id() + "' hat keine Klick-Aktionen.");
            return;
        }
        info(sender, "Klick-Aktionen für '" + npc.id() + "':");
        for (NpcAction action : npc.actions()) {
            info(sender, "  #" + action.position() + " [" + action.type().name().toLowerCase(Locale.ROOT) + "] " + action.payload());
        }
    }

    private void reload(CommandSender sender, String[] args) {
        if (args.length != 1) {
            throw new IllegalArgumentException("Verwendung: /npc reload");
        }
        reloadAction.run();
        success(sender, "NPC-Konfiguration und Datenbank wurden neu geladen.");
    }

    private void list(CommandSender sender) {
        List<NpcDefinition> npcs = npcService.list();
        if (npcs.isEmpty()) {
            info(sender, "Es existieren keine NPCs.");
            return;
        }
        info(sender, "NPCs (" + npcs.size() + "): " + npcs.stream()
                .map(npc -> npc.id() + "(" + npc.modelId() + ")")
                .collect(Collectors.joining(", ")));
    }

    private void help(CommandSender sender) {
        info(sender, "/npc create <id> <modelId> | delete | list | teleporthere");
        info(sender, "/npc turn <id> <yaw> [pitch] | lookat <id> <spieler> | name <id> <text|off>");
        info(sender, "/npc idle <id> <animation> | animate <id> <animation> [loop] | random <id> <sekunden|0> <a,b>");
        info(sender, "/npc addcmd <id> <server|player|console> <ziel> | delcmd <id> <nummer> | cmds <id> | reload");
    }

    private Player playerOnly(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        throw new IllegalStateException("Dieser Befehl muss im Spiel ausgeführt werden.");
    }

    private void requireLength(String[] args, int minimum, String usage) {
        if (args.length < minimum) {
            throw new IllegalArgumentException("Verwendung: " + usage);
        }
    }

    private String join(String[] args, int first) {
        return String.join(" ", Arrays.copyOfRange(args, first, args.length)).trim();
    }

    private void success(CommandSender sender, String message) {
        sender.sendMessage(Component.text("[NPC] " + message));
    }

    private void info(CommandSender sender, String message) {
        sender.sendMessage(Component.text("[NPC] " + message));
    }

    private void error(CommandSender sender, String message) {
        sender.sendMessage(Component.text("[NPC] Fehler: " + message));
    }

    private void noPermission(CommandSender sender) {
        error(sender, "Dafür fehlt die Berechtigung.");
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return prefix(args[0], List.of("create", "delete", "list", "teleporthere", "turn", "lookat", "name", "idle",
                    "animate", "random", "addcmd", "delcmd", "cmds", "reload", "help"));
        }
        if (args.length == 2 && !args[0].equalsIgnoreCase("create")) {
            return prefix(args[1], npcService.list().stream().map(NpcDefinition::id).toList());
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("create")) {
            return prefix(args[2], npcService.availableModels());
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("addcmd")) {
            return prefix(args[2], List.of("server", "player", "console"));
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("lookat")) {
            return prefix(args[2], Bukkit.getOnlinePlayers().stream().map(Player::getName).toList());
        }
        return List.of();
    }

    private List<String> prefix(String current, List<String> candidates) {
        String lower = current.toLowerCase(Locale.ROOT);
        return candidates.stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}
