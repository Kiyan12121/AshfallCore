package dev.ashfall.core;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * Plays a cue file: a plain text script of timed server commands.
 *
 * Cue files live in plugins/AshfallCore/cues/<name>.txt. One step per line:
 *   # a comment, ignored
 *   wait 4.5           pause for 4.5 seconds
 *   anything else      run as a server command (as console)
 *
 * {player} in any line is replaced with the name of the player who started the cue.
 *
 * Usage:
 *   /cue play <name>   start a cue file
 *   /cue stop          stop the running cue
 *   /cue list          list the cue files
 */
public final class CueRunner {

    private static final String PLAYER_TOKEN = "{player}";

    private final JavaPlugin plugin;
    private final File cueDir;
    private BukkitTask pending;
    private boolean running;

    public CueRunner(JavaPlugin plugin) {
        this.plugin = plugin;
        this.cueDir = new File(plugin.getDataFolder(), "cues");
    }

    public void ensureFolder() {
        if (!cueDir.exists() && !cueDir.mkdirs()) {
            plugin.getLogger().severe("Could not create " + cueDir.getPath());
        }
    }

    public void stop() {
        if (pending != null) {
            pending.cancel();
            pending = null;
        }
        running = false;
    }

    /** Cue names, sorted, for menus. */
    public List<String> names() {
        List<String> names = new ArrayList<>();
        String[] files = cueDir.list((dir, name) -> name.endsWith(".txt"));
        if (files != null) {
            for (String file : files) {
                names.add(file.substring(0, file.length() - 4));
            }
        }
        java.util.Collections.sort(names);
        return names;
    }

    public boolean isRunning() {
        return running;
    }

    // ----- commands -----

    public boolean handleCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return usage(sender);
        }
        switch (args[0].toLowerCase()) {
            case "play" -> {
                if (args.length != 2) return usage(sender);
                if (running) {
                    sender.sendMessage("A cue is already running. Use /cue stop first.");
                    return true;
                }
                String playerName = sender instanceof Player p ? p.getName() : null;
                if (playerName == null) {
                    sender.sendMessage("Run /cue play from in-game so {player} can be filled in.");
                    return true;
                }
                play(sender, args[1], playerName);
            }
            case "stop" -> {
                stop();
                sender.sendMessage("Cue stopped.");
            }
            case "list" -> {
                String[] names = cueDir.list((dir, name) -> name.endsWith(".txt"));
                if (names == null || names.length == 0) {
                    sender.sendMessage("No cue files yet. Put .txt files in plugins/AshfallCore/cues/.");
                    return true;
                }
                for (String name : names) {
                    sender.sendMessage(name.substring(0, name.length() - 4));
                }
            }
            default -> {
                return usage(sender);
            }
        }
        return true;
    }

    // ----- playback -----

    private void play(CommandSender sender, String cueName, String playerName) {
        if (!cueName.matches("[A-Za-z0-9_-]+")) {
            sender.sendMessage("Cue names can only use letters, numbers, - and _.");
            return;
        }
        File file = new File(cueDir, cueName + ".txt");
        if (!file.exists()) {
            sender.sendMessage("No cue file called " + cueName + ".txt.");
            return;
        }

        List<Step> steps;
        try {
            steps = parse(Files.readAllLines(file.toPath(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            sender.sendMessage("Could not read " + cueName + ". Check the server console.");
            plugin.getLogger().severe("Failed to read cue " + cueName + ": " + e.getMessage());
            return;
        }

        running = true;
        sender.sendMessage("Playing cue " + cueName + " (" + steps.size() + " steps).");
        runFrom(steps, 0, playerName);
    }

    private void runFrom(List<Step> steps, int index, String playerName) {
        while (index < steps.size()) {
            Step step = steps.get(index);
            if (step.waitTicks() > 0) {
                final int next = index + 1;
                pending = Bukkit.getScheduler().runTaskLater(plugin,
                        () -> runFrom(steps, next, playerName), step.waitTicks());
                return;
            }
            dispatch(step.command().replace(PLAYER_TOKEN, playerName));
            index++;
        }
        running = false;
        pending = null;
    }

    private void dispatch(String command) {
        try {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
        } catch (CommandException e) {
            plugin.getLogger().warning("Cue command failed: " + command + " (" + e.getMessage() + ")");
        }
    }

    // ----- parsing -----

    private List<Step> parse(List<String> lines) {
        List<Step> steps = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (line.toLowerCase().startsWith("wait ")) {
                try {
                    double seconds = Double.parseDouble(line.substring(5).trim());
                    long ticks = Math.round(seconds * 20.0);
                    if (ticks > 0) {
                        steps.add(new Step(ticks, null));
                    }
                } catch (NumberFormatException e) {
                    plugin.getLogger().warning("Bad wait line in cue, skipped: " + line);
                }
            } else {
                String command = line;
                if (command.toLowerCase().startsWith("cmd ")) {
                    command = command.substring(4).trim();
                }
                if (command.startsWith("/")) {
                    command = command.substring(1);
                }
                steps.add(new Step(0L, command));
            }
        }
        return steps;
    }

    /** A step is either a pause (waitTicks > 0) or a command to run. */
    private record Step(long waitTicks, String command) {
    }

    private boolean usage(CommandSender sender) {
        sender.sendMessage("Usage: /cue play <name> | stop | list");
        return true;
    }
}
