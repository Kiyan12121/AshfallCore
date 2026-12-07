package dev.ashfall.core;

import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Saves a box of blocks to a file and restores it later, so a scene can be
 * reset between retakes. Files are written to plugins/AshfallCore/regions/.
 */
public final class AshfallCore extends JavaPlugin {

    /** Safety cap so an accidental huge selection cannot freeze the server. */
    private static final long MAX_BLOCKS = 500_000L;
    private static final String SEPARATOR = "|";

    private File regionDir;
    private BuildModeManager buildModes;
    private NpcManager npcs;
    private PvpManager pvp;
    private CueRunner cues;
    private AshfallMenu menu;

    @Override
    public void onEnable() {
        regionDir = new File(getDataFolder(), "regions");
        if (!regionDir.exists() && !regionDir.mkdirs()) {
            getLogger().severe("Could not create " + regionDir.getPath());
        }
        buildModes = new BuildModeManager();
        getServer().getPluginManager().registerEvents(buildModes, this);
        npcs = new NpcManager(this);
        npcs.load();
        pvp = new PvpManager();
        getServer().getPluginManager().registerEvents(pvp, this);
        cues = new CueRunner(this);
        cues.ensureFolder();
        menu = new AshfallMenu(npcs, cues, pvp);
        getServer().getPluginManager().registerEvents(menu, this);
        getLogger().info("AshfallCore enabled. Regions folder: " + regionDir.getPath());
    }

    @Override
    public void onDisable() {
        if (cues != null) {
            cues.stop();
        }
        if (npcs != null) {
            npcs.shutdown();
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        switch (command.getName().toLowerCase()) {
            case "region" -> {
                return handleRegion(sender, args);
            }
            case "fillrandom" -> {
                return RandomFill.handle(sender, args);
            }
            case "buildmode" -> {
                return buildModes.handleCommand(sender, args);
            }
            case "fake" -> {
                return FakeMessages.handle(sender, args);
            }
            case "npc" -> {
                return npcs.handleCommand(sender, args);
            }
            case "pvp" -> {
                return pvp.handlePvp(sender, args);
            }
            case "duel" -> {
                return pvp.handleDuel(sender, args);
            }
            case "cue" -> {
                return cues.handleCommand(sender, args);
            }
            case "ash" -> {
                return handleAsh(sender, args);
            }
            default -> {
                return false;
            }
        }
    }

    private boolean handleAsh(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can open the Ashfall menu.");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("menu")) {
            menu.open(player);
            return true;
        }
        sender.sendMessage("Usage: /ash [menu]");
        return true;
    }

    private boolean handleRegion(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use /region.");
            return true;
        }
        if (args.length == 0) {
            return false;
        }

        switch (args[0].toLowerCase()) {
            case "save" -> handleSave(player, args);
            case "restore" -> handleRestore(player, args);
            default -> {
                return false;
            }
        }
        return true;
    }

    private void handleSave(Player player, String[] args) {
        if (args.length != 8) {
            player.sendMessage("Usage: /region save <name> <x1> <y1> <z1> <x2> <y2> <z2>");
            return;
        }
        String name = args[1];
        if (!isValidName(name)) {
            player.sendMessage("Region names can only use letters, numbers, - and _.");
            return;
        }

        int x1, y1, z1, x2, y2, z2;
        try {
            x1 = Integer.parseInt(args[2]);
            y1 = Integer.parseInt(args[3]);
            z1 = Integer.parseInt(args[4]);
            x2 = Integer.parseInt(args[5]);
            y2 = Integer.parseInt(args[6]);
            z2 = Integer.parseInt(args[7]);
        } catch (NumberFormatException e) {
            player.sendMessage("Coordinates must be whole numbers.");
            return;
        }

        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
        int minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
        int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);

        long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (volume > MAX_BLOCKS) {
            player.sendMessage("That selection is " + volume + " blocks. The limit is " + MAX_BLOCKS + ".");
            return;
        }

        World world = player.getWorld();
        File file = regionFile(name);

        try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            writer.write(world.getName());
            writer.newLine();
            for (int x = minX; x <= maxX; x++) {
                for (int y = minY; y <= maxY; y++) {
                    for (int z = minZ; z <= maxZ; z++) {
                        Block block = world.getBlockAt(x, y, z);
                        writer.write(x + " " + y + " " + z + SEPARATOR + block.getBlockData().getAsString());
                        writer.newLine();
                    }
                }
            }
        } catch (IOException e) {
            getLogger().severe("Failed to save region " + name + ": " + e.getMessage());
            player.sendMessage("Could not save region " + name + ". Check the server console.");
            return;
        }

        player.sendMessage("Saved region " + name + " (" + volume + " blocks).");
    }

    private void handleRestore(Player player, String[] args) {
        if (args.length != 2) {
            player.sendMessage("Usage: /region restore <name>");
            return;
        }
        String name = args[1];
        if (!isValidName(name)) {
            player.sendMessage("Region names can only use letters, numbers, - and _.");
            return;
        }

        File file = regionFile(name);
        if (!file.exists()) {
            player.sendMessage("No saved region called " + name + ".");
            return;
        }

        List<String> lines;
        try {
            lines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            getLogger().severe("Failed to read region " + name + ": " + e.getMessage());
            player.sendMessage("Could not read region " + name + ". Check the server console.");
            return;
        }

        if (lines.isEmpty()) {
            player.sendMessage("Region " + name + " is empty.");
            return;
        }

        World world = Bukkit.getWorld(lines.get(0));
        if (world == null) {
            player.sendMessage("The world " + lines.get(0) + " is not loaded.");
            return;
        }

        int restored = 0;
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            int sep = line.indexOf(SEPARATOR);
            if (sep < 0) {
                continue;
            }
            String[] coords = line.substring(0, sep).split(" ");
            if (coords.length != 3) {
                continue;
            }
            try {
                int x = Integer.parseInt(coords[0]);
                int y = Integer.parseInt(coords[1]);
                int z = Integer.parseInt(coords[2]);
                BlockData data = Bukkit.createBlockData(line.substring(sep + 1));
                world.getBlockAt(x, y, z).setBlockData(data, false);
                restored++;
            } catch (IllegalArgumentException e) {
                getLogger().warning("Skipped bad line in region " + name + ": " + line);
            }
        }

        player.sendMessage("Restored region " + name + " (" + restored + " blocks).");
    }

    private File regionFile(String name) {
        return new File(regionDir, name + ".txt");
    }

    private boolean isValidName(String name) {
        return name.matches("[A-Za-z0-9_-]+");
    }
}
