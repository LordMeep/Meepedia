package de.lordmeep.meepedia.data;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientSuggestionProvider;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.flag.FeatureFlags;

/**
 * Alle Befehle: die Schreibweise kommt aus dem Spiel selbst (eigener Befehlsbaum wie auf einem Server, plus der Baum,
 * den der Server schickt), Erklärungen und Beispiele für Vanilla-Befehle aus {@code commands.json}.
 */
public final class CommandIndex {
    private CommandIndex() {}

    public record Arg(String title, String desc) {}

    /** Handgeschriebene Infos zu einem Vanilla-Befehl */
    public static final class Info {
        public String name, cat, desc, popular;
        public int op;
        public final List<String> tasks = new ArrayList<>(), notes = new ArrayList<>(), related = new ArrayList<>();
        public final Map<String, Arg> args = new HashMap<>();
        public final List<String[]> examples = new ArrayList<>();
    }

    /** Ein Befehl, wie er in der Liste steht. origin: „minecraft“, „mod“ (eigener Baum, nicht Vanilla), „server“ (nur vom Server) */
    public record Cmd(String name, Info info, String origin, String modName, List<String> aliases) {
        public String desc() {
            if (info != null) return info.desc;
            return origin.equals("server") ? "From the server (a plugin or mod)." : origin.equals("mod") ? "Added by " + modName + "." : "A Minecraft command.";
        }

        public String category() {
            return info != null ? info.cat : origin.equals("minecraft") ? "technical" : "mods";
        }
    }

    private static Map<String, Info> infos;
    private static final List<String[]> CATS = new ArrayList<>();
    private static CommandDispatcher<CommandSourceStack> local;
    private static CommandSourceStack compile;
    private static boolean localTried;
    private static final Map<String, String> ALIAS = new HashMap<>();

    // ------------------------------------------------------------------ Inhalte

    public static synchronized Map<String, Info> infos() {
        if (infos != null) return infos;
        infos = new LinkedHashMap<>();
        try (var in = CommandIndex.class.getResourceAsStream("/assets/meepedia/commands.json")) {
            if (in == null) return infos;
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            for (JsonElement e : root.getAsJsonArray("categories")) {
                JsonArray a = e.getAsJsonArray();
                CATS.add(new String[]{a.get(0).getAsString(), a.get(1).getAsString()});
            }
            for (JsonElement e : root.getAsJsonArray("commands")) {
                JsonObject o = e.getAsJsonObject();
                Info i = new Info();
                i.name = o.get("name").getAsString();
                i.cat = o.get("cat").getAsString();
                i.op = o.get("op").getAsInt();
                i.desc = o.get("desc").getAsString();
                i.popular = o.has("popular") ? o.get("popular").getAsString() : null;
                for (JsonElement t : o.getAsJsonArray("tasks")) i.tasks.add(t.getAsString());
                if (o.has("notes")) for (JsonElement t : o.getAsJsonArray("notes")) i.notes.add(t.getAsString());
                if (o.has("related")) for (JsonElement t : o.getAsJsonArray("related")) i.related.add(t.getAsString());
                if (o.has("ex")) for (JsonElement t : o.getAsJsonArray("ex")) {
                    JsonArray x = t.getAsJsonArray();
                    i.examples.add(new String[]{x.get(0).getAsString(), x.get(1).getAsString()});
                }
                if (o.has("args")) for (var a : o.getAsJsonObject("args").entrySet()) {
                    String[] p = a.getValue().getAsString().split("\\|", 2);
                    i.args.put(a.getKey(), new Arg(p[0], p.length > 1 ? p[1] : ""));
                }
                infos.put(i.name, i);
            }
        } catch (Throwable t) {
            System.err.println("[Meepedia] commands.json konnte nicht gelesen werden: " + t);
        }
        return infos;
    }

    public static List<String[]> categories() {
        infos();
        return CATS;
    }

    public static String categoryName(String id) {
        for (String[] c : categories()) if (c[0].equals(id)) return c[1];
        return id.equals("mods") ? "From mods & plugins" : id;
    }

    // ------------------------------------------------------------------ Befehlsbäume

    /** Eigener Befehlsbaum wie auf einem Server (alle Befehle, alle Rechte) – auch im Hauptmenü. */
    public static synchronized CommandDispatcher<CommandSourceStack> local(MeepediaIndex idx) {
        if (local != null || localTried || idx == null || idx.lookup == null) return local;
        localTried = true;
        try {
            Commands c = new Commands(Commands.CommandSelection.ALL, CommandBuildContext.simple(idx.lookup, FeatureFlags.DEFAULT_FLAGS));
            local = c.getDispatcher();
            compile = Commands.createCompilationContext(PermissionSet.ALL_PERMISSIONS);
            for (CommandNode<CommandSourceStack> n : local.getRoot().getChildren())
                if (n.getRedirect() != null && n.getChildren().isEmpty() && n.getCommand() == null) ALIAS.put(n.getName(), n.getRedirect().getName());
        } catch (Throwable t) {
            System.err.println("[Meepedia] Befehlsbaum konnte nicht gebaut werden: " + t);
            t.printStackTrace();
            local = null;
        }
        return local;
    }

    /** Was der Server dem Spieler gerade erlaubt (null = keine Welt) */
    public static CommandDispatcher<ClientSuggestionProvider> server() {
        Minecraft mc = Minecraft.getInstance();
        return mc == null || mc.getConnection() == null ? null : mc.getConnection().getCommands();
    }

    public static boolean inWorld() {
        return server() != null;
    }

    /** true/false = darf man hier / null = keine Welt */
    public static Boolean usable(String name) {
        var s = server();
        if (s == null) return null;
        return s.getRoot().getChild(name) != null;
    }

    public static String canonical(String name) {
        return ALIAS.getOrDefault(name, name);
    }

    public static CommandNode<CommandSourceStack> node(MeepediaIndex idx, String name) {
        var d = local(idx);
        if (d == null) return null;
        CommandNode<CommandSourceStack> n = d.getRoot().getChild(canonical(name));
        if (n != null && n.getRedirect() != null && n.getChildren().isEmpty()) n = n.getRedirect();
        return n;
    }

    /** Server-Knoten (für Befehle, die nur der Server kennt) */
    public static CommandNode<ClientSuggestionProvider> serverNode(String name) {
        var s = server();
        return s == null ? null : s.getRoot().getChild(name);
    }

    /** Alle Befehle: Vanilla + Mods (eigener Baum) + nur vom Server. Aliase hängen am Hauptbefehl. */
    private static List<Cmd> allCache;
    private static Object allKey;

    public static List<Cmd> all(MeepediaIndex idx) {
        var d = local(idx);
        var sv = server();
        Object key = java.util.Arrays.asList(d, sv == null ? null : sv.getRoot(), sv == null ? 0 : sv.getRoot().getChildren().size());
        if (allCache != null && key.equals(allKey)) return allCache;
        allCache = build(idx, d);
        allKey = key;
        return allCache;
    }

    private static List<Cmd> build(MeepediaIndex idx, CommandDispatcher<CommandSourceStack> d) {
        Map<String, Info> inf = infos();
        Map<String, List<String>> aliases = new HashMap<>();
        for (var e : ALIAS.entrySet()) aliases.computeIfAbsent(e.getValue(), k -> new ArrayList<>()).add(e.getKey());
        TreeMap<String, Cmd> out = new TreeMap<>();
        if (d != null) {
            for (CommandNode<CommandSourceStack> n : d.getRoot().getChildren()) {
                if (ALIAS.containsKey(n.getName())) continue;
                String[] org = origin(n);
                out.put(n.getName(), new Cmd(n.getName(), inf.get(n.getName()), org[0], org[1], aliases.getOrDefault(n.getName(), List.of())));
            }
        } else {
            // ohne eigenen Baum: wenigstens die beschriebenen Vanilla-Befehle
            for (Info i : inf.values()) out.put(i.name, new Cmd(i.name, i, "minecraft", null, List.of()));
        }
        var s = server();
        if (s != null) {
            for (var n : s.getRoot().getChildren()) {
                String nm = n.getName();
                if (out.containsKey(nm) || ALIAS.containsKey(nm)) continue;
                if (n.getRedirect() != null && n.getChildren().isEmpty() && out.containsKey(n.getRedirect().getName())) continue;
                out.put(nm, new Cmd(nm, null, "server", null, List.of()));
            }
        }
        return new ArrayList<>(out.values());
    }

    /** Woher kommt ein Befehl? Am Code, der ihn ausführt: Minecraft selbst oder eine Mod. */
    private static String[] origin(CommandNode<CommandSourceStack> n) {
        Object cmd = findCommand(n, 0);
        if (cmd == null) return new String[]{"minecraft", null};
        Class<?> cls = cmd.getClass();
        String cn = cls.getName();
        if (cn.startsWith("net.minecraft.") || cn.startsWith("com.mojang.")) return new String[]{"minecraft", null};
        String mod = "a mod";
        try {
            var loc = cls.getProtectionDomain().getCodeSource().getLocation().toURI();
            var p = java.nio.file.Path.of(loc).toAbsolutePath().normalize();
            for (var mc : net.fabricmc.loader.api.FabricLoader.getInstance().getAllMods())
                for (var mp : mc.getOrigin().getPaths()) if (mp.toAbsolutePath().normalize().equals(p)) mod = mc.getMetadata().getName();
        } catch (Throwable ignored) {
        }
        return new String[]{"mod", mod};
    }

    private static Object findCommand(CommandNode<CommandSourceStack> n, int depth) {
        if (n.getCommand() != null) return n.getCommand();
        if (depth > 6) return null;
        for (CommandNode<CommandSourceStack> c : n.getChildren()) {
            Object o = findCommand(c, depth + 1);
            if (o != null) return o;
        }
        return null;
    }

    // ------------------------------------------------------------------ Schreibweise & Prüfung

    /** Kurzformen eines Befehls wie im Spiel: „set <time>“, „add <time>“ … (ohne den Befehlsnamen) */
    public static List<String> forms(MeepediaIndex idx, String name) {
        List<String> out = new ArrayList<>();
        var d = local(idx);
        CommandNode<CommandSourceStack> n = node(idx, name);
        if (d != null && n != null) {
            if (n.getCommand() != null) out.add("");
            for (String u : d.getSmartUsage(n, compile).values()) out.add(u);
            return out;
        }
        var s = server();
        var sn = serverNode(name);
        if (s != null && sn != null) {
            if (sn.getCommand() != null) out.add("");
            out.addAll(s.getSmartUsage(sn, Minecraft.getInstance().getConnection().getSuggestionsProvider()).values());
        }
        return out;
    }

    /** Alle Argumente (Name → Typ-Klasse) im Baum eines Befehls, in Reihenfolge des ersten Auftretens */
    public static Map<String, String> arguments(MeepediaIndex idx, String name) {
        Map<String, String> out = new LinkedHashMap<>();
        CommandNode<CommandSourceStack> n = node(idx, name);
        if (n != null) collect(n, out, 0, new java.util.HashSet<>());
        return out;
    }

    private static void collect(CommandNode<?> n, Map<String, String> out, int depth, java.util.Set<CommandNode<?>> seen) {
        if (depth > 8 || !seen.add(n)) return;
        for (CommandNode<?> c : n.getChildren()) {
            if (c instanceof ArgumentCommandNode<?, ?> a) out.putIfAbsent(a.getName(), a.getType().getClass().getSimpleName());
            collect(c, out, depth + 1, seen);
        }
    }

    private static final Map<String, String> CHECKED = new HashMap<>();

    /** null = gültig und vollständig; sonst eine kurze Fehlermeldung */
    public static String check(MeepediaIndex idx, String line) {
        String s = line.startsWith("/") ? line.substring(1) : line;
        if (CHECKED.containsKey(s)) return CHECKED.get(s);
        String r;
        var d = local(idx);
        if (d == null) r = null;
        else {
            try {
                ParseResults<CommandSourceStack> pr = d.parse(s, compile);
                if (pr.getReader().canRead()) {
                    var ex = Commands.getParseException(pr);
                    r = ex != null ? ex.getRawMessage().getString() : "Something here isn't right";
                } else if (pr.getContext().getCommand() == null && !endsInRedirect(pr)) r = "Not finished yet";
                else r = null;
            } catch (Throwable t) {
                r = null; // im Zweifel nicht meckern
            }
        }
        if (CHECKED.size() > 400) CHECKED.clear();
        CHECKED.put(s, r);
        return r;
    }

    private static boolean endsInRedirect(ParseResults<CommandSourceStack> pr) {
        var nodes = pr.getContext().getNodes();
        return !nodes.isEmpty() && nodes.get(nodes.size() - 1).getNode().getRedirect() != null;
    }

    static final Map<String, List<String>> SUGGEST = new HashMap<>();

    /** Was das Spiel an dieser Stelle vorschlägt (für Auswahllisten). prefix endet mit Leerzeichen. */
    public static List<String> suggest(MeepediaIndex idx, String prefix) {
        String s = prefix.startsWith("/") ? prefix.substring(1) : prefix;
        List<String> cached = SUGGEST.get(s);
        if (cached != null) return cached;
        List<String> out = new ArrayList<>();
        var d = local(idx);
        if (d != null) {
            try {
                var sug = d.getCompletionSuggestions(d.parse(s, compile)).getNow(null);
                if (sug != null) for (var x : sug.getList()) if (!out.contains(x.getText())) out.add(x.getText());
            } catch (Throwable ignored) {
            }
        }
        if (SUGGEST.size() > 300) SUGGEST.clear();
        SUGGEST.put(s, out);
        return out;
    }

    // ------------------------------------------------------------------ Werte für ein Argument

    private static final Map<Object, List<String>> REG = new HashMap<>();

    /** Name der Argument-Art; bei inneren Klassen (RangeArgument.Ints) die äußere */
    public static String typeName(Object type) {
        Class<?> c = type.getClass();
        Class<?> e = c.getEnclosingClass();
        return e != null && c.getSimpleName().length() <= 8 ? e.getSimpleName() : c.getSimpleName();
    }

    private static final Map<String, Object[]> OPTS = new HashMap<>();

    /**
     * Mögliche Werte für ein Argument: aus der passenden Registry (Biome, Effekte, Items …), aus den Daten des Spiels
     * (Fortschritte, Rezepte, Beutetabellen …), feste Wortlisten, sonst was das Spiel vorschlägt. prefix = Zeile bis vor
     * das Argument (mit Leerzeichen am Ende). Kurz zwischengespeichert, weil jedes Bild danach fragt.
     */
    public static List<String> options(MeepediaIndex idx, String prefix, ArgumentCommandNode<?, ?> a) {
        String ck = System.identityHashCode(a) + "|" + prefix;
        Object[] hit = OPTS.get(ck);
        long now = System.currentTimeMillis();
        if (hit != null && now - (long) hit[0] < 4000) {
            @SuppressWarnings("unchecked") List<String> l = (List<String>) hit[1];
            return l;
        }
        List<String> r = computeOptions(idx, prefix, a);
        if (OPTS.size() > 200) OPTS.clear();
        OPTS.put(ck, new Object[]{now, r});
        return r;
    }

    private static List<String> computeOptions(MeepediaIndex idx, String prefix, ArgumentCommandNode<?, ?> a) {
        Object type = a.getType();
        String t = typeName(type);
        String p = (prefix.startsWith("/") ? prefix.substring(1) : prefix).trim();
        String cmd = p.contains(" ") ? p.substring(0, p.indexOf(' ')) : p;
        String nm = a.getName();
        List<String> fixed = switch (t) {
            case "ItemArgument" -> reg(idx, net.minecraft.core.registries.Registries.ITEM, false);
            case "ItemPredicateArgument" -> reg(idx, net.minecraft.core.registries.Registries.ITEM, true);
            case "BlockStateArgument" -> reg(idx, net.minecraft.core.registries.Registries.BLOCK, false);
            case "BlockPredicateArgument" -> reg(idx, net.minecraft.core.registries.Registries.BLOCK, true);
            case "ParticleArgument" -> reg(idx, net.minecraft.core.registries.Registries.PARTICLE_TYPE, false);
            case "DimensionArgument" -> List.of("minecraft:overworld", "minecraft:the_nether", "minecraft:the_end");
            case "GameModeArgument" -> List.of("survival", "creative", "adventure", "spectator");
            case "ColorArgument" -> List.of("white", "gray", "dark_gray", "black", "red", "dark_red", "gold", "yellow", "green", "dark_green", "aqua", "dark_aqua", "blue", "dark_blue", "light_purple", "dark_purple", "reset");
            case "EntityAnchorArgument" -> List.of("feet", "eyes");
            case "HeightmapTypeArgument" -> List.of("world_surface", "motion_blocking", "motion_blocking_no_leaves", "ocean_floor");
            case "TemplateMirrorArgument" -> List.of("none", "front_back", "left_right");
            case "TemplateRotationArgument" -> List.of("none", "clockwise_90", "180", "counterclockwise_90");
            case "SwizzleArgument" -> List.of("xyz", "xz", "y", "x", "z");
            case "OperationArgument" -> List.of("=", "+=", "-=", "*=", "/=", "%=", "<", ">", "><");
            case "SlotArgument" -> slots(false);
            case "SlotsArgument" -> slots(true);
            case "FunctionArgument" -> dataIds("function", true);
            case "NbtPathArgument" -> nbtPaths(p);
            default -> null;
        };
        if (fixed != null) return fixed;
        if (t.equals("StringArgumentType")) {
            if (cmd.equals("help") && nm.equals("command")) {
                List<String> out = new ArrayList<>();
                for (Cmd c : all(idx)) out.add(c.name());
                return out;
            }
            if (cmd.equals("advancement") && nm.equals("criterion")) {
                String[] tok = p.split(" ");
                return criteria(tok[tok.length - 1]);
            }
            if (cmd.equals("datapack") && (nm.equals("name") || nm.equals("existing"))) {
                boolean enabled = nm.equals("existing") || p.startsWith("datapack disable");
                List<String> dp = dataPacks(enabled);
                if (!dp.isEmpty()) return dp;
            }
        }
        // Registry-Argumente (Ressource, Ressource oder Tag …): Feld „registryKey“
        for (Class<?> c = type.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (var f : c.getDeclaredFields()) {
                if (!net.minecraft.resources.ResourceKey.class.isAssignableFrom(f.getType())) continue;
                try {
                    f.setAccessible(true);
                    Object k = f.get(type);
                    if (k instanceof net.minecraft.resources.ResourceKey<?> rk) {
                        @SuppressWarnings({"unchecked", "rawtypes"})
                        List<String> l = reg(idx, (net.minecraft.resources.ResourceKey) rk, t.contains("Tag"));
                        if (l.isEmpty()) l = dataIds(rk.identifier().getPath(), false); // Fortschritte, Rezepte, Beutetabellen …
                        if (!l.isEmpty()) return l;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        List<String> sug = suggest(idx, prefix);
        if (sug.isEmpty()) sug = serverSuggest(prefix);
        return sug;
    }

    private static List<String> slotCache, slotsCache;

    private static List<String> slots(boolean ranges) {
        List<String> c = ranges ? slotsCache : slotCache;
        if (c != null) return c;
        List<String> out = new ArrayList<>();
        try {
            (ranges ? net.minecraft.world.inventory.SlotRanges.allNames() : net.minecraft.world.inventory.SlotRanges.singleSlotNames()).forEach(out::add);
        } catch (Throwable ignored) {
        }
        // die wichtigsten zuerst
        List<String> first = new ArrayList<>(List.of("weapon.mainhand", "weapon.offhand", "armor.head", "armor.chest", "armor.legs", "armor.feet", "hotbar.*", "inventory.*", "container.*", "enderchest.*"));
        first.retainAll(out);
        out.removeAll(first);
        first.addAll(out);
        if (ranges) slotsCache = first;
        else slotCache = first;
        return first;
    }

    /** Häufige Stellen in Daten (für /data get, /data modify, /function with …) */
    private static List<String> nbtPaths(String line) {
        if (line.contains(" block ")) return List.of("Items", "Items[0]", "CustomName", "Lock", "front_text", "Book");
        if (line.contains(" storage ")) return List.of();
        return List.of("Health", "Pos", "Motion", "Rotation", "Inventory", "SelectedItem", "XpLevel", "foodLevel", "Tags", "CustomName", "UUID", "Air", "Fire",
                "OnGround", "equipment.mainhand", "Inventory[0]", "Attributes", "active_effects", "NoAI", "Invulnerable");
    }

    private static final Map<String, Object[]> DATA = new HashMap<>();

    /**
     * Namen aus den Daten des Spiels („advancement“, „recipe“, „loot_table“, „function“ …): in einer Einzelspielerwelt
     * vom eingebauten Server (mit allen Datenpaketen), sonst aus den Vanilla-Daten im Spiel.
     */
    public static List<String> dataIds(String folder, boolean tags) {
        Minecraft mc = Minecraft.getInstance();
        var srv = mc == null ? null : mc.getSingleplayerServer();
        String key = folder + "|" + tags + "|" + System.identityHashCode(srv);
        Object[] hit = DATA.get(key);
        long now = System.currentTimeMillis();
        if (hit != null && (srv == null || now - (long) hit[0] < 10000)) {
            @SuppressWarnings("unchecked") List<String> l = (List<String>) hit[1];
            return l;
        }
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        try {
            if (srv != null) {
                switch (folder) {
                    case "advancement" -> srv.getAdvancements().getAllAdvancements().forEach(h -> out.add(h.id().toString()));
                    case "recipe" -> srv.getRecipeManager().getRecipes().forEach(h -> out.add(h.id().identifier().toString()));
                    case "function" -> {
                        srv.getFunctions().getFunctionNames().forEach(i -> out.add(i.toString()));
                        if (tags) srv.getFunctions().getTagNames().forEach(i -> out.add("#" + i));
                    }
                    default -> {
                        var rk = net.minecraft.resources.ResourceKey.createRegistryKey(net.minecraft.resources.Identifier.withDefaultNamespace(folder));
                        srv.reloadableRegistries().lookup().lookup(rk).ifPresent(l -> l.listElementIds().forEach(k -> out.add(k.identifier().toString())));
                    }
                }
            }
            if (out.isEmpty()) {
                var pack = net.minecraft.server.packs.repository.ServerPacksSource.createVanillaPackSource();
                String pre = folder + "/";
                pack.fullResources().listResources(net.minecraft.server.packs.PackType.SERVER_DATA, "minecraft", folder, (id, sup) -> {
                    String path = id.getPath();
                    if (!path.endsWith(".json") && !path.endsWith(".mcfunction")) return;
                    path = path.substring(path.startsWith(pre) ? pre.length() : 0, path.lastIndexOf('.'));
                    out.add(id.getNamespace() + ":" + path);
                });
            }
        } catch (Throwable e) {
            System.err.println("[Meepedia] Daten „" + folder + "“ nicht lesbar: " + e);
        }
        List<String> l = new ArrayList<>(out);
        if (folder.equals("advancement")) {
            // die vielen Rezept-Freischaltungen nach hinten
            List<String> rec = new ArrayList<>();
            l.removeIf(v -> v.contains(":recipes/") && rec.add(v));
            l.addAll(rec);
        }
        DATA.put(key, new Object[]{now, l});
        return l;
    }

    private static final Map<String, List<String>> CRIT = new HashMap<>();

    /** Teile (Kriterien) eines Fortschritts: vom eingebauten Server, sonst aus der Vanilla-Datei */
    public static List<String> criteria(String advId) {
        List<String> c = CRIT.get(advId);
        if (c != null) return c;
        List<String> out = new ArrayList<>();
        try {
            var id = net.minecraft.resources.Identifier.tryParse(advId);
            if (id != null) {
                Minecraft mc = Minecraft.getInstance();
                var srv = mc == null ? null : mc.getSingleplayerServer();
                var h = srv == null ? null : srv.getAdvancements().get(id);
                if (h != null) out.addAll(h.value().criteria().keySet());
                else {
                    var pack = net.minecraft.server.packs.repository.ServerPacksSource.createVanillaPackSource().fullResources();
                    var sup = pack.getResource(net.minecraft.server.packs.PackType.SERVER_DATA,
                            net.minecraft.resources.Identifier.fromNamespaceAndPath(id.getNamespace(), "advancement/" + id.getPath() + ".json"));
                    if (sup != null) try (var in = sup.get()) {
                        JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                        if (o.has("criteria")) out.addAll(o.getAsJsonObject("criteria").keySet());
                    }
                }
            }
        } catch (Throwable e) {
            System.err.println("[Meepedia] Teile von " + advId + " nicht lesbar: " + e);
        }
        if (CRIT.size() > 200) CRIT.clear();
        CRIT.put(advId, out);
        return out;
    }

    /** Datenpakete der Einzelspielerwelt: aktive (enabled = true) oder noch nicht aktive */
    private static List<String> dataPacks(boolean enabled) {
        List<String> out = new ArrayList<>();
        try {
            Minecraft mc = Minecraft.getInstance();
            var srv = mc == null ? null : mc.getSingleplayerServer();
            if (srv == null) return out;
            var repo = srv.getPackRepository();
            var sel = repo.getSelectedIds();
            for (String id : repo.getAvailableIds()) if (sel.contains(id) == enabled) out.add(id.contains(" ") || id.contains("/") ? "\"" + id + "\"" : id);
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** Spielregel-Name und Erklärung aus der Sprachdatei („pvp“ → Enable pvp / Controls whether …) */
    public static String[] gameRule(String id) {
        String k = "gamerule." + (id.startsWith("minecraft:") ? id.substring(10) : id);
        try {
            var lang = net.minecraft.locale.Language.getInstance();
            String n = lang.has(k) ? lang.getOrDefault(k) : null;
            String d = lang.has(k + ".description") ? lang.getOrDefault(k + ".description") : null;
            return new String[]{n, d};
        } catch (Throwable t) {
            return new String[]{null, null};
        }
    }

    /** Titel eines Fortschritts aus der Sprachdatei, sonst null */
    public static String advancementTitle(String id) {
        try {
            String path = id.substring(id.indexOf(':') + 1);
            String k = "advancements." + path.replace('/', '.') + ".title";
            var lang = net.minecraft.locale.Language.getInstance();
            return lang.has(k) ? lang.getOrDefault(k) : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<String> reg(MeepediaIndex idx, net.minecraft.resources.ResourceKey key, boolean tags) {
        Object ck = java.util.List.of(key, tags);
        List<String> c = REG.get(ck);
        if (c != null) return c;
        List<String> out = new ArrayList<>();
        try {
            java.util.Optional<? extends net.minecraft.core.HolderLookup.RegistryLookup<?>> l = idx == null || idx.lookup == null ? java.util.Optional.empty() : idx.lookup.lookup(key);
            if (l.isPresent()) {
                l.get().listElementIds().forEach(k -> out.add(k.identifier().toString()));
                if (tags) l.get().listTagIds().forEach(k -> out.add("#" + k.location().toString()));
            } else {
                var r = net.minecraft.core.registries.BuiltInRegistries.REGISTRY.getValue(key.identifier());
                if (r != null) for (Object id : r.keySet()) out.add(id.toString());
                if (tags && r != null) r.getTags().forEach(t -> out.add("#" + ((net.minecraft.core.HolderSet.Named<?>) t).key().location()));
            }
        } catch (Throwable e) {
            System.err.println("[Meepedia] Werte für " + key + " nicht lesbar: " + e);
        }
        java.util.Collections.sort(out);
        out.remove("minecraft:air");
        REG.put(ck, out);
        return out;
    }

    /** In einer Welt: was der Server-Baum vorschlägt (z. B. Spielernamen, Teams, Ziele) */
    private static List<String> serverSuggest(String prefix) {
        var s = server();
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        try {
            String p = prefix.startsWith("/") ? prefix.substring(1) : prefix;
            var src = Minecraft.getInstance().getConnection().getSuggestionsProvider();
            var sug = s.getCompletionSuggestions(s.parse(p, src)).getNow(null);
            if (sug != null) for (var x : sug.getList()) if (!out.contains(x.getText())) out.add(x.getText());
        } catch (Throwable ignored) {
        }
        return out;
    }

    /** höchste Stufe einer Verzauberung (0 = unbekannt) */
    public static int maxLevel(MeepediaIndex idx, String id) {
        try {
            var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.ENCHANTMENT, net.minecraft.resources.Identifier.parse(id));
            var h = idx.lookup.lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT).get(key);
            return h.map(r -> r.value().getMaxLevel()).orElse(0);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static List<String> enchantments(MeepediaIndex idx) {
        return reg(idx, net.minecraft.core.registries.Registries.ENCHANTMENT, false);
    }

    // ------------------------------------------------------------------ Suche nach Aufgabe

    public record Found(Cmd cmd, int score, String why) {}

    public static List<Found> search(MeepediaIndex idx, String query) {
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.startsWith("/")) q = q.substring(1);
        List<Found> out = new ArrayList<>();
        if (q.isEmpty()) return out;
        for (Cmd c : all(idx)) {
            int best = MeepediaSearch.score(c.name(), c.name(), q);
            String why = null;
            for (String a : c.aliases()) best = Math.min(best, MeepediaSearch.score(a, a, q));
            if (c.info() != null) {
                for (String t : c.info().tasks) {
                    int sc = MeepediaSearch.score(t, t.replace(' ', '_'), q) + 3;
                    if (sc < best) {
                        best = sc;
                        why = t;
                    }
                }
                if (best >= MeepediaSearch.NONE && c.info().desc.toLowerCase(Locale.ROOT).contains(q)) best = 900;
            }
            if (best < MeepediaSearch.NONE) out.add(new Found(c, best, why));
        }
        out.sort((a, b) -> a.score() != b.score() ? Integer.compare(a.score(), b.score()) : a.cmd().name().compareTo(b.cmd().name()));
        return out;
    }
}
