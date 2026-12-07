package dev.grants;

import dev.grants.storage.SqlDatabase;
import dev.grants.util.Text;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * Staff-only "X has granted Y [Rank] for: reason" messages on every server.
 * Store purchases and other grants have separate toggles: /storealertstoggle (/ast) and /grantsalertstoggle (/gst),
 * saved in alert-toggles.yml on this server.
 */
public final class StaffAlerts implements CommandExecutor {

    public static final String GRANTS = "grant-alerts-off";
    public static final String STORE = "store-alerts-off";

    private final GrantsPlugin plugin;
    private final File file;
    private final YamlConfiguration toggles;

    StaffAlerts(GrantsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "alert-toggles.yml");
        this.toggles = YamlConfiguration.loadConfiguration(file);
    }

    private String permission() {
        return plugin.settings().getString("staff-alerts.permission", "proton.staff");
    }

    private boolean disabled(Player p, String key) {
        return toggles.getStringList(key).contains(p.getUniqueId().toString());
    }

    /** Shows the alert to staff here and on every other server, except {@code exclude} (whoever did it; may be null). */
    public void send(final boolean store, String exclude, String message) {
        if (message == null || !plugin.settings().getBoolean("staff-alerts.enabled", true)) return;
        final String msg = message;
        final String skip = exclude == null ? "" : exclude;
        here(store, skip, msg);
        final SqlDatabase sql = plugin.store().database();
        if (sql != null) sql.async(() -> sql.sendMessage(SqlDatabase.BROADCAST,
                "staff:" + plugin.serverId() + ":" + (store ? "store" : "grant") + ":" + skip + ":" + msg));
    }

    /** "staff:<server>:<grant|store>:<exclude>:<message>" from another server ({@code rest} = everything after the server). */
    public void fromServer(String server, String rest) {
        if (server.equals(plugin.serverId())) return;
        String[] parts = rest.split(":", 3);
        if (parts.length < 3) return;
        here(parts[0].equals("store"), parts[1], parts[2]);
    }

    private void here(boolean store, String exclude, String message) {
        String colored = Text.color(message);
        String perm = permission();
        String key = store ? STORE : GRANTS;
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!exclude.isEmpty() && p.getName().equalsIgnoreCase(exclude)) continue;
            if (p.hasPermission(perm) && !disabled(p, key)) p.sendMessage(colored);
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(Text.color("&cOnly players can use this."));
            return true;
        }
        Player p = (Player) sender;
        if (!p.hasPermission(permission())) {
            plugin.send(p, "no-permission");
            return true;
        }
        boolean store = command.getName().equalsIgnoreCase("storealertstoggle");
        String key = store ? STORE : GRANTS;
        List<String> off = toggles.getStringList(key);
        String id = p.getUniqueId().toString();
        boolean nowDisabled = !off.remove(id);
        if (nowDisabled) off.add(id);
        toggles.set(key, off);
        try {
            toggles.save(file);
        } catch (IOException e) {
            plugin.getLogger().warning("Could not save alert-toggles.yml: " + e.getMessage());
        }
        plugin.sendRaw(p, (store ? "store-alerts-" : "grant-alerts-") + (nowDisabled ? "disabled" : "enabled"));
        return true;
    }
}
