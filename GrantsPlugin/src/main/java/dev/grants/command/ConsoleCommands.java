package dev.grants.command;

import dev.grants.GrantService;
import dev.grants.GrantService.Target;
import dev.grants.GrantsPlugin;
import dev.grants.gui.GrantItems;
import dev.grants.model.Grant;
import dev.grants.util.Durations;
import net.luckperms.api.model.group.Group;
import org.bukkit.command.CommandSender;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** /grants add, remove, history and store from the console (or a command block): typed out in full instead of menus. */
final class ConsoleCommands {

    private final GrantsPlugin plugin;

    ConsoleCommands(GrantsPlugin plugin) {
        this.plugin = plugin;
    }

    /** /grants add <player> <rank> <duration> <reason...> */
    void add(CommandSender sender, String label, String[] args) {
        if (args.length < 5) {
            plugin.send(sender, "console-usage-add", "label", label);
            return;
        }
        final Group group = grantableGroup(args[2]);
        if (group == null) {
            plugin.send(sender, "unknown-rank", "rank", args[2]);
            return;
        }
        final long duration = Durations.parse(args[3]);
        if (duration == Durations.INVALID) {
            plugin.send(sender, "console-invalid-duration", "input", args[3]);
            return;
        }
        final String reason = String.join(" ", Arrays.copyOfRange(args, 4, args.length));
        withTarget(sender, args[1], t -> plugin.service().grant(actor(sender), t, group.getName(), duration, reason));
    }

    /** /grants store <player> <item...>: announces a store purchase that isn't a rank (e.g. Tebex package commands). */
    void store(CommandSender sender, String label, String[] args) {
        if (args.length < 3) {
            plugin.send(sender, "console-usage-store", "label", label);
            return;
        }
        final String item = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
        withTarget(sender, args[1], t -> {
            plugin.storeAnnouncer().item(t, item);
            plugin.send(sender, "store-announced", "player", t.name(), "item", item);
        });
    }

    /**
     * /grants remove <player> <rank> [note...]. If the note mentions "store" (Tebex refund / chargeback commands like
     * "grants remove {username} elite Refunded Rank From Store"), only grants that came from the store are removed:
     * a rank staff gave them stays.
     */
    void remove(CommandSender sender, String label, String[] args) {
        if (args.length < 3) {
            plugin.send(sender, "console-usage-remove", "label", label);
            return;
        }
        final String rank = args[2];
        final boolean storeOnly = args.length > 3
                && String.join(" ", Arrays.copyOfRange(args, 3, args.length)).toLowerCase(Locale.ROOT).contains("store");
        withTarget(sender, args[1], t -> {
            List<Grant> grants = new ArrayList<Grant>();
            for (Grant g : plugin.store().active(t.uuid())) {
                if (!g.group().equalsIgnoreCase(rank)) continue;
                if (storeOnly && !plugin.storeAnnouncer().isStoreReason(g.reason())) continue;
                grants.add(g);
            }
            if (!grants.isEmpty()) {
                plugin.service().remove(storeOnly ? storeActor(sender) : actor(sender), grants);
                return;
            }
            if (storeOnly) {
                plugin.send(sender, "console-no-store-grant", "player", t.name(), "rank", rank);
                return;
            }
            // No record in Grants (e.g. given with /lp): remove it if LuckPerms says they have it.
            plugin.service().currentGroups(t.uuid()).whenComplete((groups, ex) -> plugin.sync(() -> {
                Group group = plugin.service().group(rank);
                if (ex != null || group == null || plugin.service().isDefaultGroup(group.getName())
                        || !groups.contains(group.getName().toLowerCase(Locale.ROOT))) {
                    plugin.send(sender, "console-not-granted", "player", t.name(), "rank", rank);
                    return;
                }
                plugin.service().removeUntracked(actor(sender), t, group.getName());
            }));
        });
    }

    /** /grants history <player>: one line per grant. */
    void history(CommandSender sender, String label, String[] args) {
        if (args.length < 2) {
            plugin.send(sender, "usage-player", "label", label, "command", "history");
            return;
        }
        withTarget(sender, args[1], t -> {
            List<Grant> grants = plugin.store().history(t.uuid());
            plugin.sendRaw(sender, "console-history.header", "player", t.name(), "count", String.valueOf(grants.size()));
            if (grants.isEmpty()) {
                plugin.sendRaw(sender, "console-history.empty", "player", t.name());
                return;
            }
            for (Grant g : grants) {
                String key = g.isActive() ? "console-history.active"
                        : g.removedBy() != null ? "console-history.removed" : "console-history.expired";
                String[] ph = GrantItems.placeholders(plugin, g);
                // {rank} in the rank's LuckPerms colour (its colour code wins over the &f before it in messages.yml).
                for (int i = 0; i < ph.length; i += 2) {
                    if (ph[i].equals("rank")) ph[i + 1] = plugin.service().coloredRank(g.group());
                }
                plugin.sendRaw(sender, key, ph);
            }
        });
    }

    private Group grantableGroup(String name) {
        for (Group g : plugin.service().grantableGroups()) if (g.getName().equalsIgnoreCase(name)) return g;
        return null;
    }

    /** Resolves the name, loads their grants, then runs {@code action} on the main thread. */
    private void withTarget(final CommandSender sender, final String name, final Consumer<Target> action) {
        plugin.service().resolve(name).whenComplete((target, ex) -> plugin.sync(() -> {
            if (ex != null || target == null) {
                plugin.send(sender, "player-not-found", "player", name);
                return;
            }
            plugin.service().refresh(target.uuid(), () -> action.accept(target));
        }));
    }

    /** The console: no rank hierarchy, saved as config.yml -> console-name. */
    private GrantService.Actor actor(final CommandSender sender) {
        return actor(sender, plugin.consoleName());
    }

    /** Store refunds / chargebacks: saved as removed by "Store". */
    private GrantService.Actor storeActor(final CommandSender sender) {
        return actor(sender, "Store");
    }

    private GrantService.Actor actor(final CommandSender sender, final String name) {
        return new GrantService.Actor() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean canManage(String group) {
                return true;
            }

            @Override
            public void reply(boolean success, String key, String... placeholders) {
                plugin.send(sender, key, placeholders);
            }
        };
    }
}
