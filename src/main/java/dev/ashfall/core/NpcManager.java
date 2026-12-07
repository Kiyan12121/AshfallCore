package dev.ashfall.core;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Scripted NPCs built on Mannequin entities. Each NPC record has a skin and a
 * list of waypoints. Spawning can place a group of copies that walk together
 * in a small formation. Records are saved to plugins/AshfallCore/npcs.yml.
 */
public final class NpcManager {

    /** Blocks moved per walk tick. The walk timer runs every 2 ticks. */
    private static final double STEP = 0.25;
    private static final long WALK_PERIOD_TICKS = 2L;
    /** How close an NPC must be to a waypoint before it counts as reached. */
    private static final double REACH_DISTANCE = 0.3;
    private static final double SAY_RANGE = 30.0;
    /** Gap between NPCs in a group formation. */
    private static final double FORMATION_SPACING = 1.2;
    private static final int FORMATION_COLUMNS = 3;
    /** Largest group that /npc spawn will create at once. */
    public static final int MAX_GROUP = 20;

    private final JavaPlugin plugin;
    private final File file;
    private final NamespacedKey scriptKey;
    private final Map<String, ScriptNpc> npcs = new LinkedHashMap<>();
    private final Map<String, BukkitTask> walks = new HashMap<>();

    public NpcManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "npcs.yml");
        this.scriptKey = new NamespacedKey(plugin, "script_npc");
    }

    /** One saved NPC record. Its spawned copies are tracked by UUID. */
    public static final class ScriptNpc {
        final String id;
        final String skin;
        final List<Location> waypoints = new ArrayList<>();
        final List<UUID> entityIds = new ArrayList<>();

        ScriptNpc(String id, String skin) {
            this.id = id;
            this.skin = skin;
        }
    }

    // ----- persistence -----

    public void load() {
        removeOrphans();
        if (!file.exists()) {
            return;
        }
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        for (String id : yaml.getKeys(false)) {
            String skin = yaml.getString(id + ".skin", id);
            ScriptNpc npc = new ScriptNpc(id, skin);
            for (String point : yaml.getStringList(id + ".waypoints")) {
                Location loc = parseLocation(point);
                if (loc != null) {
                    npc.waypoints.add(loc);
                }
            }
            npcs.put(id, npc);
        }
        plugin.getLogger().info("Loaded " + npcs.size() + " script NPC(s).");
    }

    public void save() {
        YamlConfiguration yaml = new YamlConfiguration();
        for (ScriptNpc npc : npcs.values()) {
            yaml.set(npc.id + ".skin", npc.skin);
            List<String> points = new ArrayList<>();
            for (Location loc : npc.waypoints) {
                points.add(formatLocation(loc));
            }
            yaml.set(npc.id + ".waypoints", points);
        }
        try {
            if (!file.getParentFile().exists()) {
                file.getParentFile().mkdirs();
            }
            yaml.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Could not save npcs.yml: " + e.getMessage());
        }
    }

    /** Stops walks and removes spawned NPCs so no duplicates are left after a restart. */
    public void shutdown() {
        for (BukkitTask task : walks.values()) {
            task.cancel();
        }
        walks.clear();
        for (ScriptNpc npc : npcs.values()) {
            despawn(npc);
        }
        save();
    }

    /** Removes script NPCs left behind by a crash or restart in chunks that are loaded. */
    private void removeOrphans() {
        for (World world : Bukkit.getWorlds()) {
            for (Mannequin m : world.getEntitiesByClass(Mannequin.class)) {
                if (m.getPersistentDataContainer().has(scriptKey, PersistentDataType.BYTE)) {
                    m.remove();
                }
            }
        }
    }

    // ----- commands -----

    /**
     * /npc create <id> <skin>
     * /npc spawn <id> [count]
     * /npc addpoint <id>
     * /npc walk <id>
     * /npc stop <id>
     * /npc say <id> <message...>
     * /npc remove <id>
     * /npc list
     */
    public boolean handleCommand(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return usage(sender);
        }

        switch (args[0].toLowerCase()) {
            case "create" -> {
                if (args.length != 3) return usage(sender);
                if (!isValidId(args[1])) {
                    sender.sendMessage("NPC ids can only use letters, numbers, - and _.");
                    return true;
                }
                if (npcs.containsKey(args[1])) {
                    sender.sendMessage("An NPC called " + args[1] + " already exists.");
                    return true;
                }
                npcs.put(args[1], new ScriptNpc(args[1], args[2]));
                save();
                sender.sendMessage("Created NPC " + args[1] + " with skin " + args[2] + ".");
            }
            case "spawn" -> {
                if (args.length < 2 || args.length > 3) return usage(sender);
                ScriptNpc npc = npcs.get(args[1]);
                if (npc == null) return notFound(sender, args[1]);

                int count = 1;
                if (args.length == 3) {
                    try {
                        count = Integer.parseInt(args[2]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage("The count must be a whole number.");
                        return true;
                    }
                    if (count < 1 || count > MAX_GROUP) {
                        sender.sendMessage("The count must be between 1 and " + MAX_GROUP + ".");
                        return true;
                    }
                }

                Location at;
                if (!npc.waypoints.isEmpty()) {
                    at = npc.waypoints.get(0).clone();
                } else if (sender instanceof Player player) {
                    at = player.getLocation();
                    npc.waypoints.add(at.clone());
                    save();
                } else {
                    sender.sendMessage("Add a waypoint first, or run this in-game.");
                    return true;
                }

                despawn(npc);
                spawnGroup(npc, at, count);
                sender.sendMessage("Spawned " + count + " " + npc.id + ".");
            }
            case "addpoint" -> {
                if (args.length != 2) return usage(sender);
                ScriptNpc npc = npcs.get(args[1]);
                if (npc == null) return notFound(sender, args[1]);
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("Only players can add a waypoint.");
                    return true;
                }
                npc.waypoints.add(player.getLocation());
                save();
                sender.sendMessage(npc.id + " now has " + npc.waypoints.size() + " waypoint(s).");
            }
            case "walk" -> {
                if (args.length != 2) return usage(sender);
                ScriptNpc npc = npcs.get(args[1]);
                if (npc == null) return notFound(sender, args[1]);
                if (!walk(npc)) {
                    sender.sendMessage(npc.id + " needs to be spawned and have waypoints first.");
                    return true;
                }
                sender.sendMessage(npc.id + " is walking its route.");
            }
            case "stop" -> {
                if (args.length != 2) return usage(sender);
                ScriptNpc npc = npcs.get(args[1]);
                if (npc == null) return notFound(sender, args[1]);
                stopWalk(npc.id);
                sender.sendMessage(npc.id + " has stopped.");
            }
            case "say" -> {
                if (args.length < 3) return usage(sender);
                ScriptNpc npc = npcs.get(args[1]);
                if (npc == null) return notFound(sender, args[1]);
                String text = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                say(npc, text);
            }
            case "remove" -> {
                if (args.length != 2) return usage(sender);
                ScriptNpc npc = npcs.get(args[1]);
                if (npc == null) return notFound(sender, args[1]);
                stopWalk(npc.id);
                despawn(npc);
                npcs.remove(npc.id);
                save();
                sender.sendMessage("Removed " + npc.id + ".");
            }
            case "list" -> {
                if (npcs.isEmpty()) {
                    sender.sendMessage("No script NPCs yet.");
                    return true;
                }
                for (ScriptNpc npc : npcs.values()) {
                    sender.sendMessage(npc.id + " (skin " + npc.skin + ", "
                            + npc.waypoints.size() + " waypoint(s), "
                            + findAll(npc).size() + " spawned)");
                }
            }
            default -> {
                return usage(sender);
            }
        }
        return true;
    }

    /** NPC ids in creation order, for menus. */
    public List<String> ids() {
        return new ArrayList<>(npcs.keySet());
    }

    // ----- actions -----

    private void spawnGroup(ScriptNpc npc, Location at, int count) {
        for (int i = 0; i < count; i++) {
            Location spot = at.clone().add(formationOffset(i));
            Mannequin m = spot.getWorld().spawn(spot, Mannequin.class);
            m.setProfile(ResolvableProfile.resolvableProfile().name(npc.skin).build());
            m.setImmovable(true);
            m.getPersistentDataContainer().set(scriptKey, PersistentDataType.BYTE, (byte) 1);
            npc.entityIds.add(m.getUniqueId());
        }
    }

    /** Puts group members in a grid around the spawn point so they don't overlap. */
    private Vector formationOffset(int index) {
        double x = (index % FORMATION_COLUMNS) * FORMATION_SPACING;
        double z = (index / FORMATION_COLUMNS) * FORMATION_SPACING;
        return new Vector(x, 0, z);
    }

    private void despawn(ScriptNpc npc) {
        for (Mannequin m : findAll(npc)) {
            m.remove();
        }
        npc.entityIds.clear();
    }

    private List<Mannequin> findAll(ScriptNpc npc) {
        List<Mannequin> result = new ArrayList<>();
        for (UUID id : npc.entityIds) {
            Entity entity = Bukkit.getEntity(id);
            if (entity instanceof Mannequin m && !m.isDead()) {
                result.add(m);
            }
        }
        return result;
    }

    private boolean walk(ScriptNpc npc) {
        if (findAll(npc).isEmpty() || npc.waypoints.isEmpty()) {
            return false;
        }
        stopWalk(npc.id);

        int[] index = {0};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            List<Mannequin> group = findAll(npc);
            if (group.isEmpty()) {
                stopWalk(npc.id);
                return;
            }
            Location waypoint = npc.waypoints.get(index[0]);
            boolean allArrived = true;

            for (int i = 0; i < group.size(); i++) {
                Mannequin entity = group.get(i);
                Location target = waypoint.clone().add(formationOffset(i));
                Location current = entity.getLocation();
                if (!current.getWorld().equals(target.getWorld())) {
                    continue;
                }
                double distance = current.distance(target);
                if (distance <= REACH_DISTANCE) {
                    continue;
                }
                allArrived = false;
                Vector direction = target.toVector().subtract(current.toVector()).normalize();
                Location next = current.clone().add(direction.clone().multiply(Math.min(STEP, distance)));
                next.setDirection(direction);
                entity.teleport(next);
            }

            if (allArrived) {
                index[0]++;
                if (index[0] >= npc.waypoints.size()) {
                    stopWalk(npc.id);
                }
            }
        }, 0L, WALK_PERIOD_TICKS);

        walks.put(npc.id, task);
        return true;
    }

    private void stopWalk(String id) {
        BukkitTask task = walks.remove(id);
        if (task != null) {
            task.cancel();
        }
    }

    private void say(ScriptNpc npc, String text) {
        List<Mannequin> group = findAll(npc);
        Location origin = !group.isEmpty()
                ? group.get(0).getLocation()
                : (npc.waypoints.isEmpty() ? null : npc.waypoints.get(0));
        String line = ChatColor.YELLOW + "<" + npc.id + "> " + ChatColor.WHITE + text;

        if (origin == null) {
            Bukkit.broadcastMessage(line);
            return;
        }
        for (Player player : origin.getWorld().getPlayers()) {
            if (player.getLocation().distance(origin) <= SAY_RANGE) {
                player.sendMessage(line);
            }
        }
    }

    // ----- helpers -----

    private boolean notFound(CommandSender sender, String id) {
        sender.sendMessage("No NPC called " + id + ".");
        return true;
    }

    private boolean usage(CommandSender sender) {
        sender.sendMessage("Usage: /npc create <id> <skin> | spawn <id> [count] | addpoint <id> | walk <id> | stop <id> | say <id> <message> | remove <id> | list");
        return true;
    }

    private boolean isValidId(String id) {
        return id.matches("[A-Za-z0-9_-]+");
    }

    private String formatLocation(Location loc) {
        return loc.getWorld().getName() + ";" + loc.getX() + ";" + loc.getY() + ";" + loc.getZ()
                + ";" + loc.getYaw() + ";" + loc.getPitch();
    }

    private Location parseLocation(String text) {
        String[] parts = text.split(";");
        if (parts.length != 6) {
            return null;
        }
        World world = Bukkit.getWorld(parts[0]);
        if (world == null) {
            return null;
        }
        try {
            return new Location(world,
                    Double.parseDouble(parts[1]),
                    Double.parseDouble(parts[2]),
                    Double.parseDouble(parts[3]),
                    Float.parseFloat(parts[4]),
                    Float.parseFloat(parts[5]));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
