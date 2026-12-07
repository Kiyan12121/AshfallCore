package dev.ashfall.core;

import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-player build restrictions for scenes.
 * BUILD: the player can place blocks but not break them.
 * BREAK: the player can break blocks but not place them.
 * OFF: normal behaviour.
 */
public final class BuildModeManager implements Listener {

    public enum Mode { OFF, BUILD, BREAK }

    private final Map<UUID, Mode> modes = new ConcurrentHashMap<>();

    public Mode getMode(Player player) {
        return modes.getOrDefault(player.getUniqueId(), Mode.OFF);
    }

    public void setMode(Player player, Mode mode) {
        if (mode == Mode.OFF) {
            modes.remove(player.getUniqueId());
        } else {
            modes.put(player.getUniqueId(), mode);
        }
    }

    /** Usage: /buildmode <build|break|off> [player] */
    public boolean handleCommand(CommandSender sender, String[] args) {
        if (args.length < 1 || args.length > 2) {
            sender.sendMessage("Usage: /buildmode <build|break|off> [player]");
            return true;
        }

        Mode mode;
        switch (args[0].toLowerCase()) {
            case "build" -> mode = Mode.BUILD;
            case "break" -> mode = Mode.BREAK;
            case "off" -> mode = Mode.OFF;
            default -> {
                sender.sendMessage("Mode must be build, break or off.");
                return true;
            }
        }

        Player target;
        if (args.length == 2) {
            target = org.bukkit.Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage("No online player called " + args[1] + ".");
                return true;
            }
        } else if (sender instanceof Player self) {
            target = self;
        } else {
            sender.sendMessage("Console must name a player: /buildmode <mode> <player>");
            return true;
        }

        setMode(target, mode);
        sender.sendMessage("Build mode for " + target.getName() + " is now " + mode.name().toLowerCase() + ".");
        return true;
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        if (getMode(event.getPlayer()) == Mode.BUILD) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        if (getMode(event.getPlayer()) == Mode.BREAK) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        modes.remove(event.getPlayer().getUniqueId());
    }
}
