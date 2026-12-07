package dev.ashfall.core;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Fills a box with a random mix of blocks, for rubble, debris and cracked ground.
 * Usage: /fillrandom <x1> <y1> <z1> <x2> <y2> <z2> <MATERIAL,MATERIAL,...>
 */
public final class RandomFill {

    private static final long MAX_BLOCKS = 500_000L;

    private RandomFill() {
    }

    public static boolean handle(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use /fillrandom.");
            return true;
        }
        if (args.length != 7) {
            player.sendMessage("Usage: /fillrandom <x1> <y1> <z1> <x2> <y2> <z2> <MATERIAL,MATERIAL,...>");
            return true;
        }

        int x1, y1, z1, x2, y2, z2;
        try {
            x1 = Integer.parseInt(args[0]);
            y1 = Integer.parseInt(args[1]);
            z1 = Integer.parseInt(args[2]);
            x2 = Integer.parseInt(args[3]);
            y2 = Integer.parseInt(args[4]);
            z2 = Integer.parseInt(args[5]);
        } catch (NumberFormatException e) {
            player.sendMessage("Coordinates must be whole numbers.");
            return true;
        }

        List<Material> materials = new ArrayList<>();
        for (String raw : args[6].split(",")) {
            Material material = Material.matchMaterial(raw.trim());
            if (material == null || !material.isBlock()) {
                player.sendMessage("Not a block: " + raw.trim());
                return true;
            }
            materials.add(material);
        }
        if (materials.isEmpty()) {
            player.sendMessage("Give at least one block name.");
            return true;
        }

        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
        int minY = Math.min(y1, y2), maxY = Math.max(y1, y2);
        int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);

        long volume = (long) (maxX - minX + 1) * (maxY - minY + 1) * (maxZ - minZ + 1);
        if (volume > MAX_BLOCKS) {
            player.sendMessage("That selection is " + volume + " blocks. The limit is " + MAX_BLOCKS + ".");
            return true;
        }

        World world = player.getWorld();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    Material pick = materials.get(random.nextInt(materials.size()));
                    world.getBlockAt(x, y, z).setType(pick, false);
                }
            }
        }

        player.sendMessage("Filled " + volume + " blocks with " + materials.size() + " random block type(s).");
        return true;
    }
}
