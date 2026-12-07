package dev.grants;

import dev.grants.GrantService.Target;
import dev.grants.storage.SqlDatabase;
import dev.grants.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.UUID;

/**
 * "[Store] > Steve has purchased [Elite] from the store." for everyone on the network.
 * A rank grant counts as a store purchase when its reason is one of config.yml -> store.reasons
 * (e.g. Tebex runs "grants add {username} elite perm Bought Rank From Store"); other items use
 * "grants store {username} <item>". If the buyer isn't online, it's announced when they next join.
 */
public final class StoreAnnouncer {

    /** Marks a saved or sent message as a store announcement for everyone, not a private message. */
    private static final String MARK = "store-announce:";

    private final GrantsPlugin plugin;

    StoreAnnouncer(GrantsPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean enabled() {
        return plugin.settings().getBoolean("store.enabled", true);
    }

    /** True if a grant with this reason came from the store. */
    public boolean isStoreReason(String reason) {
        if (reason == null || !enabled()) return false;
        List<String> reasons = plugin.settings().getStringList("store.reasons");
        if (reasons.isEmpty()) reasons = java.util.Collections.singletonList("Bought Rank From Store");
        for (String r : reasons) if (r != null && r.trim().equalsIgnoreCase(reason.trim())) return true;
        return false;
    }

    /**
     * They bought a rank: the rank shown as its prefix, their name in the colour it shows with in game
     * (their highest rank, which may be one they already had).
     */
    public void rank(final Target target, final String group) {
        if (!enabled()) return;
        final String prefix = plugin.service().prefixOrName(group);
        plugin.service().coloredName(target, name -> announce(target.uuid(), message(name, prefix)));
    }

    /** They bought something that isn't a rank: their name in their current rank colour, the item in yellow. */
    public void item(final Target target, final String item) {
        if (!enabled()) return;
        plugin.service().coloredName(target, name -> announce(target.uuid(), message(name, "&e" + item)));
    }

    private String message(String player, String item) {
        String msg = plugin.messages().getString("store-announcement",
                "&8[&5Store&8] &7> {player} &fhas purchased {item} &ffrom the store.");
        return Text.apply(msg, "player", player, "item", item);
    }

    /** Announces now if the buyer is online (here or on another server), otherwise when they next join. */
    private void announce(UUID buyer, String message) {
        if (message == null || message.isEmpty()) return;
        if (Bukkit.getPlayer(buyer) != null) {
            everywhere(message);
            return;
        }
        // Saved until they join; also sent live in case they're on another server right now.
        // Whichever server delivers it first claims the saved copy, so it's announced once.
        plugin.pending().add(buyer, MARK + message);
        final SqlDatabase sql = plugin.store().database();
        if (sql != null) sql.async(() -> sql.sendMessage(buyer, MARK + message));
    }

    /** A saved or live message for a player: announces it if it's a store purchase. Returns false for other messages. */
    public boolean deliver(String text) {
        if (text == null || !text.startsWith(MARK)) return false;
        everywhere(text.substring(MARK.length()));
        return true;
    }

    /** Shows it on this server and tells every other server to show it too. */
    private void everywhere(final String message) {
        here(message);
        final SqlDatabase sql = plugin.store().database();
        if (sql != null) sql.async(() -> sql.sendMessage(SqlDatabase.BROADCAST, "store:" + plugin.serverId() + ":" + message));
    }

    /** "store:<server>:<message>" from another server. */
    public void fromServer(String server, String message) {
        if (!server.equals(plugin.serverId())) here(message);
    }

    private void here(String message) {
        String colored = Text.color(message);
        for (Player p : Bukkit.getOnlinePlayers()) p.sendMessage(colored);
        Bukkit.getConsoleSender().sendMessage(colored);
    }
}
