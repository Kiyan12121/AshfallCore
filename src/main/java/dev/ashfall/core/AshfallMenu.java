package dev.ashfall.core;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/**
 * A chest-style control panel for the scene tools, opened with /ash.
 *
 *   Top row:     PvP toggle (slot 0), stop the running cue (slot 2)
 *   Middle rows: one icon per NPC (slots 9 to 44)
 *                left click spawns 1, shift-left spawns 5,
 *                right click walks, shift-right stops
 *   Bottom row:  one icon per cue file (slots 45 to 53), click to play
 */
public final class AshfallMenu implements Listener {

    private static final String TITLE = ChatColor.DARK_RED + "Ashfall Control";
    private static final int SIZE = 54;
    private static final int PVP_SLOT = 0;
    private static final int STOP_SLOT = 2;
    private static final int STATUS_SLOT = 4;
    private static final int NPC_START = 9;
    private static final int NPC_END = 44;
    private static final int CUE_START = 45;
    private static final int CUE_END = 53;

    private final NpcManager npcs;
    private final CueRunner cues;
    private final PvpManager pvp;

    public AshfallMenu(NpcManager npcs, CueRunner cues, PvpManager pvp) {
        this.npcs = npcs;
        this.cues = cues;
        this.pvp = pvp;
    }

    public void open(Player player) {
        MenuHolder holder = new MenuHolder();
        Inventory inventory = Bukkit.createInventory(holder, SIZE, TITLE);
        holder.inventory = inventory;
        render(inventory);
        player.openInventory(inventory);
    }

    private void render(Inventory inventory) {
        boolean pvpOn = pvp.isGlobalPvp();
        inventory.setItem(PVP_SLOT, item(
                pvpOn ? Material.RED_WOOL : Material.LIME_WOOL,
                "PvP: " + (pvpOn ? "ON" : "OFF"),
                List.of("Click to switch")));

        inventory.setItem(STOP_SLOT, item(
                Material.BARRIER,
                "Stop cue",
                List.of(cues.isRunning() ? "A cue is running" : "No cue is running")));

        inventory.setItem(STATUS_SLOT, item(
                Material.BOOK,
                "Ashfall SMP",
                List.of("NPCs in the middle", "Cue files along the bottom")));

        List<String> ids = npcs.ids();
        for (int i = 0; i < ids.size() && NPC_START + i <= NPC_END; i++) {
            inventory.setItem(NPC_START + i, item(
                    Material.ARMOR_STAND,
                    ids.get(i),
                    List.of("Left click: spawn 1",
                            "Shift-left click: spawn 5",
                            "Right click: walk",
                            "Shift-right click: stop")));
        }

        List<String> cueNames = cues.names();
        for (int i = 0; i < cueNames.size() && CUE_START + i <= CUE_END; i++) {
            inventory.setItem(CUE_START + i, item(
                    Material.WRITABLE_BOOK,
                    cueNames.get(i),
                    List.of("Click to play")));
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder() instanceof MenuHolder)) {
            return;
        }
        event.setCancelled(true);
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }

        int slot = event.getRawSlot();
        if (slot < 0 || slot >= SIZE) {
            return;
        }

        if (slot == PVP_SLOT) {
            pvp.handlePvp(player, new String[]{pvp.isGlobalPvp() ? "off" : "on"});
        } else if (slot == STOP_SLOT) {
            cues.handleCommand(player, new String[]{"stop"});
        } else if (slot >= NPC_START && slot <= NPC_END) {
            List<String> ids = npcs.ids();
            int index = slot - NPC_START;
            if (index >= ids.size()) {
                return;
            }
            String id = ids.get(index);
            if (event.isLeftClick()) {
                npcs.handleCommand(player, new String[]{"spawn", id, event.isShiftClick() ? "5" : "1"});
            } else if (event.isRightClick()) {
                npcs.handleCommand(player, new String[]{event.isShiftClick() ? "stop" : "walk", id});
            }
        } else if (slot >= CUE_START && slot <= CUE_END) {
            List<String> names = cues.names();
            int index = slot - CUE_START;
            if (index >= names.size()) {
                return;
            }
            cues.handleCommand(player, new String[]{"play", names.get(index)});
        } else {
            return;
        }

        player.closeInventory();
    }

    private ItemStack item(Material material, String name, List<String> lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(ChatColor.AQUA + name);
            meta.setLore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    /** Marks our menus so the click handler ignores every other inventory. */
    private static final class MenuHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }
}
