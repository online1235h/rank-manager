package com.rankmanager;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class RankPlugin extends JavaPlugin implements Listener, TabExecutor {

    /** Per-player stored data. */
    static class PData {
        String name = "?";
        String rank = null;      // preset rank key
        String prefix = null;    // custom prefix (overrides rank prefix)
        long expiry = 0;         // 0 = permanent (applies to the preset rank only)
        List<String> perms = new ArrayList<>();
    }

    /** Preset rank. */
    static class Rank {
        String key;
        String prefix = "";
        List<String> permissions = new ArrayList<>();
        List<String> groups = new ArrayList<>();
    }

    private final Map<UUID, PData> data = new LinkedHashMap<>();
    private final Map<String, Rank> ranks = new LinkedHashMap<>();
    private final Map<UUID, PermissionAttachment> attachments = new HashMap<>();
    private File dataFile;
    private File ranksFile;

    private static final String TAG = "&8[&bRanks&8] ";

    // ------------------------------------------------------------------ lifecycle

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");
        ranksFile = new File(getDataFolder(), "ranks.yml");
        if (!ranksFile.exists()) saveResource("ranks.yml", false);

        loadRanks();
        loadData();

        Bukkit.getPluginManager().registerEvents(this, this);
        for (String cmd : new String[]{"setrank", "setprefix", "per", "unper", "addrank",
                "addper", "removerank", "createrank", "rank", "player"}) {
            if (getCommand(cmd) != null) {
                getCommand(cmd).setExecutor(this);
                getCommand(cmd).setTabCompleter(this);
            }
        }

        // Check for expired ranks every 30 seconds
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                PData d = data.get(p.getUniqueId());
                if (d != null && isExpired(d)) {
                    expire(d);
                    saveData();
                    apply(p);
                    p.sendMessage(color(TAG + "&cYour rank has expired."));
                }
            }
        }, 600L, 600L);

        for (Player p : Bukkit.getOnlinePlayers()) apply(p);
        getLogger().info("RankManager enabled with " + ranks.size() + " preset ranks.");
    }

    @Override
    public void onDisable() {
        for (PermissionAttachment a : attachments.values()) {
            try { a.remove(); } catch (Exception ignored) { }
        }
        attachments.clear();
    }

    // ------------------------------------------------------------------ storage

    private void loadRanks() {
        ranks.clear();
        YamlConfiguration y = YamlConfiguration.loadConfiguration(ranksFile);
        ConfigurationSection sec = y.getConfigurationSection("ranks");
        if (sec == null) return;
        for (String key : sec.getKeys(false)) {
            Rank r = new Rank();
            r.key = key.toLowerCase();
            r.prefix = sec.getString(key + ".prefix", "");
            r.permissions = new ArrayList<>(sec.getStringList(key + ".permissions"));
            r.groups = new ArrayList<>(sec.getStringList(key + ".groups"));
            ranks.put(r.key, r);
        }
    }

    private void saveRanks() {
        YamlConfiguration y = new YamlConfiguration();
        for (Rank r : ranks.values()) {
            y.set("ranks." + r.key + ".prefix", r.prefix);
            y.set("ranks." + r.key + ".permissions", r.permissions);
            y.set("ranks." + r.key + ".groups", r.groups);
        }
        try { y.save(ranksFile); } catch (IOException e) { getLogger().severe("Could not save ranks.yml: " + e.getMessage()); }
    }

    private void loadData() {
        data.clear();
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        ConfigurationSection sec = y.getConfigurationSection("players");
        if (sec == null) return;
        for (String id : sec.getKeys(false)) {
            try {
                UUID u = UUID.fromString(id);
                PData d = new PData();
                d.name = sec.getString(id + ".name", "?");
                d.rank = sec.getString(id + ".rank", null);
                d.prefix = sec.getString(id + ".prefix", null);
                d.expiry = sec.getLong(id + ".expiry", 0);
                d.perms = new ArrayList<>(sec.getStringList(id + ".perms"));
                data.put(u, d);
            } catch (IllegalArgumentException ignored) { }
        }
    }

    private void saveData() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, PData> e : data.entrySet()) {
            PData d = e.getValue();
            if (d.rank == null && d.prefix == null && d.perms.isEmpty()) continue;
            String p = "players." + e.getKey();
            y.set(p + ".name", d.name);
            y.set(p + ".rank", d.rank);
            y.set(p + ".prefix", d.prefix);
            y.set(p + ".expiry", d.expiry);
            y.set(p + ".perms", d.perms);
        }
        try { y.save(dataFile); } catch (IOException ex) { getLogger().severe("Could not save data.yml: " + ex.getMessage()); }
    }

    // ------------------------------------------------------------------ helpers

    private static String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s == null ? "" : s);
    }

    private void msg(CommandSender s, String m) {
        s.sendMessage(color(TAG + m));
    }

    private boolean isExpired(PData d) {
        return d.rank != null && d.expiry > 0 && System.currentTimeMillis() >= d.expiry;
    }

    private void expire(PData d) {
        d.rank = null;
        d.expiry = 0;
    }

    private Rank activeRank(PData d) {
        if (d == null || d.rank == null || isExpired(d)) return null;
        return ranks.get(d.rank);
    }

    private String prefixOf(PData d) {
        if (d == null) return "";
        if (d.prefix != null) return d.prefix;
        Rank r = activeRank(d);
        return r != null ? r.prefix : "";
    }

    private PData pd(OfflinePlayer t) {
        PData d = data.computeIfAbsent(t.getUniqueId(), k -> new PData());
        if (t.getName() != null) d.name = t.getName();
        return d;
    }

    private OfflinePlayer target(CommandSender s, String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) return online;
        @SuppressWarnings("deprecation")
        OfflinePlayer op = Bukkit.getOfflinePlayer(name);
        if (!op.hasPlayedBefore()) {
            msg(s, "&cPlayer &f" + name + " &chas never joined this server.");
            return null;
        }
        return op;
    }

    private void refresh(OfflinePlayer t) {
        Player p = t.getPlayer();
        if (p != null) apply(p);
    }

    private void refreshAll() {
        for (Player p : Bukkit.getOnlinePlayers()) apply(p);
    }

    /** Parses things like 30d, 12h, 1w, 1d12h. Returns -1 if invalid. */
    static long parseDuration(String s) {
        s = s.toLowerCase(Locale.ROOT);
        Matcher m = Pattern.compile("(\\d+)([smhdwy])").matcher(s);
        long total = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) return -1;
            long n = Long.parseLong(m.group(1));
            long unit;
            switch (m.group(2)) {
                case "s": unit = 1000L; break;
                case "m": unit = 60_000L; break;
                case "h": unit = 3_600_000L; break;
                case "d": unit = 86_400_000L; break;
                case "w": unit = 7 * 86_400_000L; break;
                default:  unit = 365 * 86_400_000L; break; // y
            }
            total += n * unit;
            end = m.end();
        }
        return (end == s.length() && total > 0) ? total : -1;
    }

    static String formatRemaining(long ms) {
        long s = Math.max(0, ms / 1000);
        long d = s / 86400; s %= 86400;
        long h = s / 3600;  s %= 3600;
        long m = s / 60;
        StringBuilder sb = new StringBuilder();
        if (d > 0) sb.append(d).append("d ");
        if (h > 0) sb.append(h).append("h ");
        sb.append(m).append("m");
        return sb.toString();
    }

    /** Turns an alias (from config.yml) into permission nodes, or the literal node. */
    private List<String> resolve(String entry) {
        List<String> l = getConfig().getStringList("permission-aliases." + entry.toLowerCase(Locale.ROOT));
        if (l.isEmpty()) return Collections.singletonList(entry);
        return l;
    }

    private void addEntries(Map<String, Boolean> out, List<String> entries) {
        for (String entry : entries) {
            boolean value = true;
            String e = entry;
            if (e.startsWith("-")) { value = false; e = e.substring(1); }
            for (String node : resolve(e)) out.put(node, value);
        }
    }

    // ------------------------------------------------------------------ applying to online players

    private void apply(Player p) {
        PData d = data.get(p.getUniqueId());

        // permissions
        PermissionAttachment old = attachments.remove(p.getUniqueId());
        if (old != null) {
            try { old.remove(); } catch (Exception ignored) { }
        }
        Map<String, Boolean> nodes = new LinkedHashMap<>();
        Rank r = activeRank(d);
        if (r != null) {
            addEntries(nodes, r.permissions);
            addEntries(nodes, r.groups);
        }
        if (d != null) addEntries(nodes, d.perms);
        if (!nodes.isEmpty()) {
            PermissionAttachment att = p.addAttachment(this);
            for (Map.Entry<String, Boolean> e : nodes.entrySet()) att.setPermission(e.getKey(), e.getValue());
            attachments.put(p.getUniqueId(), att);
        }
        p.recalculatePermissions();
        try { p.updateCommands(); } catch (Throwable ignored) { }

        // display
        String prefix = color(prefixOf(d));
        p.setDisplayName(prefix + p.getName() + ChatColor.RESET);
        if (getConfig().getBoolean("tablist-prefix", true)) {
            String tab = prefix + p.getName();
            p.setPlayerListName(tab.length() > 64 ? tab.substring(0, 64) : tab);
        }
    }

    // ------------------------------------------------------------------ events

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        PData d = data.get(e.getPlayer().getUniqueId());
        if (d != null) {
            d.name = e.getPlayer().getName();
            if (isExpired(d)) {
                expire(d);
                saveData();
                e.getPlayer().sendMessage(color(TAG + "&cYour rank has expired."));
            }
        }
        apply(e.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        PermissionAttachment a = attachments.remove(e.getPlayer().getUniqueId());
        if (a != null) {
            try { a.remove(); } catch (Exception ignored) { }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onChat(AsyncPlayerChatEvent e) {
        PData d = data.get(e.getPlayer().getUniqueId());
        String prefix = color(prefixOf(d)).replace("%", "%%");
        String fmt = getConfig().getString("chat-format", "{prefix}{name}&7: &f{message}");
        fmt = color(fmt).replace("%", "%%")
                .replace("{prefix}", prefix)
                .replace("{name}", "%1$s")
                .replace("{message}", "%2$s");
        e.setFormat(fmt);
    }

    // ------------------------------------------------------------------ commands

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!s.hasPermission("rankmanager.admin")) {
            msg(s, "&cYou don't have permission.");
            return true;
        }
        switch (c.getName().toLowerCase(Locale.ROOT)) {
            case "setrank":    return cmdSetRank(s, a);
            case "setprefix":  return cmdSetPrefix(s, a);
            case "per":        return cmdPer(s, a, true);
            case "unper":      return cmdPer(s, a, false);
            case "addrank":    return cmdAddToRank(s, a, true);
            case "addper":     return cmdAddToRank(s, a, false);
            case "removerank": return cmdRemoveRank(s, a);
            case "createrank": return cmdCreateRank(s, a);
            case "rank":       return cmdRankList(s, a);
            case "player":     return cmdPlayerRankList(s, a);
            default:           return false;
        }
    }

    /** /setrank <rank> <player> [duration] */
    private boolean cmdSetRank(CommandSender s, String[] a) {
        if (a.length < 2) return false;
        Rank r = ranks.get(a[0].toLowerCase(Locale.ROOT));
        if (r == null) {
            msg(s, "&cUnknown rank. Use &f/rank list &cto see the available ranks.");
            return true;
        }
        OfflinePlayer t = target(s, a[1]);
        if (t == null) return true;

        long dur = 0;
        if (a.length >= 3 && !a[2].equalsIgnoreCase("perm") && !a[2].equalsIgnoreCase("permanent")) {
            dur = parseDuration(a[2]);
            if (dur < 0) {
                msg(s, "&cInvalid duration. Examples: &f30d&c, &f12h&c, &f1w&c, &f1d12h");
                return true;
            }
        }
        PData d = pd(t);
        d.rank = r.key;
        d.expiry = dur > 0 ? System.currentTimeMillis() + dur : 0;
        saveData();
        refresh(t);

        String when = dur > 0 ? " for &f" + formatRemaining(dur) : " &7(permanent)";
        msg(s, "&aSet rank &f" + r.key + " &aon &f" + d.name + when + "&a.");
        if (t.getPlayer() != null) {
            t.getPlayer().sendMessage(color(TAG + "&aYou received the rank " + r.prefix + "&r" + (dur > 0 ? " &afor &f" + formatRemaining(dur) : "")));
        }
        return true;
    }

    /** /setprefix <player> <prefix...|off> */
    private boolean cmdSetPrefix(CommandSender s, String[] a) {
        if (a.length < 2) return false;
        OfflinePlayer t = target(s, a[0]);
        if (t == null) return true;
        PData d = pd(t);
        String text = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
        if (text.equalsIgnoreCase("off") || text.equalsIgnoreCase("none")) {
            d.prefix = null;
            msg(s, "&aCustom prefix removed from &f" + d.name + "&a.");
        } else {
            d.prefix = text.endsWith(" ") ? text : text + " ";
            msg(s, "&aPrefix of &f" + d.name + " &aset to: " + color(d.prefix));
        }
        saveData();
        refresh(t);
        return true;
    }

    /** /per <player> <perm>  and  /unper <player> <perm> */
    private boolean cmdPer(CommandSender s, String[] a, boolean add) {
        if (a.length < 2) return false;
        OfflinePlayer t = target(s, a[0]);
        if (t == null) return true;
        PData d = pd(t);
        String perm = a[1].toLowerCase(Locale.ROOT);
        if (add) {
            if (!d.perms.contains(perm)) d.perms.add(perm);
            msg(s, "&aGave &f" + perm + " &ato &f" + d.name + "&a.");
        } else {
            if (d.perms.remove(perm)) msg(s, "&aRemoved &f" + perm + " &afrom &f" + d.name + "&a.");
            else msg(s, "&c" + d.name + " doesn't have &f" + perm + "&c.");
        }
        saveData();
        refresh(t);
        return true;
    }

    /** /addrank <rank> <group>  and  /addper <rank> <perm> */
    private boolean cmdAddToRank(CommandSender s, String[] a, boolean group) {
        if (a.length < 2) return false;
        Rank r = ranks.get(a[0].toLowerCase(Locale.ROOT));
        if (r == null) {
            msg(s, "&cUnknown rank. Use &f/rank list&c.");
            return true;
        }
        String entry = a[1].toLowerCase(Locale.ROOT);
        List<String> list = group ? r.groups : r.permissions;
        if (!list.contains(entry)) list.add(entry);
        saveRanks();
        refreshAll();
        msg(s, "&aAdded &f" + entry + " &ato rank &f" + r.key + "&a.");
        return true;
    }

    /** /removerank <player> [all] */
    private boolean cmdRemoveRank(CommandSender s, String[] a) {
        if (a.length < 1) return false;
        OfflinePlayer t = target(s, a[0]);
        if (t == null) return true;
        PData d = data.get(t.getUniqueId());
        if (d == null || (d.rank == null && d.prefix == null && d.perms.isEmpty())) {
            msg(s, "&c" + a[0] + " has no rank.");
            return true;
        }
        d.rank = null;
        d.prefix = null;
        d.expiry = 0;
        if (a.length >= 2 && a[1].equalsIgnoreCase("all")) d.perms.clear();
        saveData();
        refresh(t);
        msg(s, "&aRank removed from &f" + d.name + "&a."
                + (d.perms.isEmpty() ? "" : " &7(personal /per permissions were kept, use &f/removerank " + d.name + " all &7to clear them)"));
        if (t.getPlayer() != null) t.getPlayer().sendMessage(color(TAG + "&cYour rank was removed."));
        return true;
    }

    /** /createrank <rank> <prefix...> */
    private boolean cmdCreateRank(CommandSender s, String[] a) {
        if (a.length < 2) return false;
        String key = a[0].toLowerCase(Locale.ROOT);
        if (ranks.containsKey(key)) {
            msg(s, "&cThat rank already exists.");
            return true;
        }
        Rank r = new Rank();
        r.key = key;
        String p = String.join(" ", Arrays.copyOfRange(a, 1, a.length));
        r.prefix = p.endsWith(" ") ? p : p + " ";
        ranks.put(key, r);
        saveRanks();
        msg(s, "&aCreated rank &f" + key + " &awith prefix " + color(r.prefix));
        return true;
    }

    /** /rank list */
    private boolean cmdRankList(CommandSender s, String[] a) {
        if (a.length < 1 || !a[0].equalsIgnoreCase("list")) return false;
        msg(s, "&eAvailable ranks (" + ranks.size() + "):");
        for (Rank r : ranks.values()) {
            String perms = r.permissions.isEmpty() ? "-" : String.join(", ", r.permissions);
            String groups = r.groups.isEmpty() ? "-" : String.join(", ", r.groups);
            s.sendMessage(color("&8- &f" + r.key + " &7| " + r.prefix + "&r&7| perms: &f" + perms + " &7| groups: &f" + groups));
        }
        return true;
    }

    /** /player rank list */
    private boolean cmdPlayerRankList(CommandSender s, String[] a) {
        if (a.length < 2 || !a[0].equalsIgnoreCase("rank") || !a[1].equalsIgnoreCase("list")) return false;
        List<String> lines = new ArrayList<>();
        for (PData d : data.values()) {
            Rank r = activeRank(d);
            if (r == null && d.prefix == null) continue;
            StringBuilder sb = new StringBuilder("&8- &f" + d.name + " &7| ");
            if (r != null) {
                sb.append("rank: &f").append(r.key).append(" &7| ");
                sb.append(d.expiry > 0 ? "left: &f" + formatRemaining(d.expiry - System.currentTimeMillis()) : "&7permanent");
            }
            if (d.prefix != null) sb.append(r != null ? " &7| " : "").append("custom prefix: ").append(d.prefix);
            lines.add(sb.toString());
        }
        msg(s, "&ePlayers with a rank (" + lines.size() + "):");
        for (String l : lines) s.sendMessage(color(l));
        return true;
    }

    // ------------------------------------------------------------------ tab completion

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        if (!s.hasPermission("rankmanager.admin")) return Collections.emptyList();
        List<String> out = new ArrayList<>();
        String name = c.getName().toLowerCase(Locale.ROOT);
        String last = a[a.length - 1].toLowerCase(Locale.ROOT);
        Set<String> aliases = Optional.ofNullable(getConfig().getConfigurationSection("permission-aliases"))
                .map(x -> x.getKeys(false)).orElse(Collections.emptySet());

        switch (name) {
            case "setrank":
                if (a.length == 1) out.addAll(ranks.keySet());
                else if (a.length == 2) Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                else if (a.length == 3) out.addAll(Arrays.asList("1d", "7d", "30d", "permanent"));
                break;
            case "setprefix":
                if (a.length == 1) Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                else if (a.length == 2) out.add("off");
                break;
            case "per":
            case "unper":
                if (a.length == 1) Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                else if (a.length == 2) out.addAll(aliases);
                break;
            case "addrank":
            case "addper":
                if (a.length == 1) out.addAll(ranks.keySet());
                else if (a.length == 2) out.addAll(aliases);
                break;
            case "removerank":
                if (a.length == 1) Bukkit.getOnlinePlayers().forEach(p -> out.add(p.getName()));
                else if (a.length == 2) out.add("all");
                break;
            case "rank":
                if (a.length == 1) out.add("list");
                break;
            case "player":
                if (a.length == 1) out.add("rank");
                else if (a.length == 2) out.add("list");
                break;
            default:
                break;
        }
        return out.stream().filter(x -> x.toLowerCase(Locale.ROOT).startsWith(last)).sorted().collect(Collectors.toList());
    }
}
