package dev.ashfall.core;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;

/**
 * Broadcasts scripted join, leave, death and queue messages for scenes.
 * These only print text; no fake player is added to the server.
 * Usage:
 *   /fake join <name>
 *   /fake leave <name>
 *   /fake death <name> <message...>
 *   /fake queue <name> <position>   (shown only to the sender)
 */
public final class FakeMessages {

    private FakeMessages() {
    }

    public static boolean handle(CommandSender sender, String[] args) {
        if (args.length < 2) {
            return usage(sender);
        }

        String type = args[0].toLowerCase();
        String name = args[1];

        switch (type) {
            case "join" -> {
                if (args.length != 2) return usage(sender);
                Bukkit.broadcastMessage(ChatColor.YELLOW + name + " joined the game");
            }
            case "leave" -> {
                if (args.length != 2) return usage(sender);
                Bukkit.broadcastMessage(ChatColor.YELLOW + name + " left the game");
            }
            case "death" -> {
                if (args.length < 3) return usage(sender);
                String message = String.join(" ", java.util.Arrays.copyOfRange(args, 2, args.length));
                Bukkit.broadcastMessage(ChatColor.GRAY + name + " " + message);
            }
            case "queue" -> {
                if (args.length != 3) return usage(sender);
                sender.sendMessage(ChatColor.AQUA + "Queue: " + name + " is position " + args[2]);
            }
            default -> {
                return usage(sender);
            }
        }
        return true;
    }

    private static boolean usage(CommandSender sender) {
        sender.sendMessage("Usage: /fake join <name> | /fake leave <name> | /fake death <name> <message> | /fake queue <name> <position>");
        return true;
    }
}
