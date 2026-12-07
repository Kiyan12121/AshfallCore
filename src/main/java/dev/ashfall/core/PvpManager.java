package dev.ashfall.core;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.attribute.Attribute;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Scripted PvP controls.
 * - A server-wide PvP switch: /pvp on | off | status
 * - One-to-one duels: /duel <player>, /duel accept, /duel deny, /duel end
 *   Duelists can only be hurt by each other, and the duel ends on a death or a quit.
 */
public final class PvpManager implements Listener {

    private boolean globalPvp = true;
    /** Pending invites: target -> challenger. */
    private final Map<UUID, UUID> invites = new HashMap<>();
    /** Active duels, stored in both directions: a -> b and b -> a. */
    private final Map<UUID, UUID> duels = new HashMap<>();

    public boolean isGlobalPvp() {
        return globalPvp;
    }

    // ----- commands -----

    public boolean handlePvp(CommandSender sender, String[] args) {
        if (args.length != 1) {
            sender.sendMessage("Usage: /pvp <on|off|status>");
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "on" -> {
                globalPvp = true;
                Bukkit.broadcastMessage(ChatColor.RED + "PvP is now ON.");
            }
            case "off" -> {
                globalPvp = false;
                Bukkit.broadcastMessage(ChatColor.GREEN + "PvP is now OFF.");
            }
            case "status" -> sender.sendMessage("PvP is " + (globalPvp ? "ON" : "OFF") + ".");
            default -> sender.sendMessage("Usage: /pvp <on|off|status>");
        }
        return true;
    }

    public boolean handleDuel(CommandSender sender, String[] args) {
        if (!(sender instanceof Player me)) {
            sender.sendMessage("Only players can duel.");
            return true;
        }
        if (args.length != 1) {
            me.sendMessage("Usage: /duel <player> | accept | deny | end");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "accept" -> {
                UUID challengerId = invites.remove(me.getUniqueId());
                Player challenger = challengerId == null ? null : Bukkit.getPlayer(challengerId);
                if (challenger == null) {
                    me.sendMessage("No duel invite is waiting for you.");
                    return true;
                }
                if (duels.containsKey(me.getUniqueId()) || duels.containsKey(challenger.getUniqueId())) {
                    me.sendMessage("One of you is already in a duel.");
                    return true;
                }
                startDuel(challenger, me);
            }
            case "deny" -> {
                UUID challengerId = invites.remove(me.getUniqueId());
                Player challenger = challengerId == null ? null : Bukkit.getPlayer(challengerId);
                if (challenger == null) {
                    me.sendMessage("No duel invite is waiting for you.");
                    return true;
                }
                challenger.sendMessage(me.getName() + " declined your duel.");
                me.sendMessage("You declined the duel.");
            }
            case "end" -> {
                UUID opponentId = duels.get(me.getUniqueId());
                if (opponentId == null) {
                    me.sendMessage("You are not in a duel.");
                    return true;
                }
                endDuel(me.getUniqueId(), "The duel was ended by " + me.getName() + ".");
            }
            default -> {
                Player target = Bukkit.getPlayerExact(args[0]);
                if (target == null) {
                    me.sendMessage("No online player called " + args[0] + ".");
                    return true;
                }
                if (target.getUniqueId().equals(me.getUniqueId())) {
                    me.sendMessage("You cannot duel yourself.");
                    return true;
                }
                if (duels.containsKey(me.getUniqueId()) || duels.containsKey(target.getUniqueId())) {
                    me.sendMessage("One of you is already in a duel.");
                    return true;
                }
                invites.put(target.getUniqueId(), me.getUniqueId());
                me.sendMessage("Duel invite sent to " + target.getName() + ".");
                target.sendMessage(ChatColor.GOLD + me.getName() + " challenges you to a duel. Type /duel accept or /duel deny.");
            }
        }
        return true;
    }

    // ----- duel flow -----

    private void startDuel(Player a, Player b) {
        duels.put(a.getUniqueId(), b.getUniqueId());
        duels.put(b.getUniqueId(), a.getUniqueId());
        heal(a);
        heal(b);
        String message = ChatColor.GOLD + "Duel started: " + a.getName() + " vs " + b.getName() + ". Fight!";
        a.sendMessage(message);
        b.sendMessage(message);
    }

    private void endDuel(UUID member, String resultMessage) {
        UUID opponentId = duels.remove(member);
        if (opponentId != null) {
            duels.remove(opponentId);
        }
        Bukkit.broadcastMessage(ChatColor.GOLD + resultMessage);
    }

    private void heal(Player player) {
        var maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
        if (maxHealth != null) {
            player.setHealth(maxHealth.getValue());
        }
    }

    // ----- listeners -----

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) {
            return;
        }
        Player attacker = attackerOf(event.getDamager());
        if (attacker == null || attacker.getUniqueId().equals(victim.getUniqueId())) {
            return;
        }

        UUID victimId = victim.getUniqueId();
        UUID attackerId = attacker.getUniqueId();

        // Two duelists can always hurt each other.
        if (attackerId.equals(duels.get(victimId))) {
            return;
        }
        // Anyone in a duel is protected from everyone else.
        if (duels.containsKey(victimId) || duels.containsKey(attackerId)) {
            event.setCancelled(true);
            return;
        }
        // Otherwise, follow the server-wide PvP switch.
        if (!globalPvp) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        UUID deadId = event.getEntity().getUniqueId();
        UUID opponentId = duels.get(deadId);
        if (opponentId == null) {
            return;
        }
        Player winner = Bukkit.getPlayer(opponentId);
        String winnerName = winner != null ? winner.getName() : "the other player";
        endDuel(deadId, winnerName + " won the duel.");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID leavingId = event.getPlayer().getUniqueId();
        invites.remove(leavingId);
        invites.values().removeIf(challenger -> challenger.equals(leavingId));

        UUID opponentId = duels.get(leavingId);
        if (opponentId != null) {
            Player opponent = Bukkit.getPlayer(opponentId);
            String opponentName = opponent != null ? opponent.getName() : "the other player";
            endDuel(leavingId, event.getPlayer().getName() + " left, so " + opponentName + " wins the duel.");
        }
    }

    private Player attackerOf(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }
}
