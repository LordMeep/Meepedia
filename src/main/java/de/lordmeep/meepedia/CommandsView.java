package de.lordmeep.meepedia;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.Font;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;

import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.TextField;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.CommandIndex;
import de.lordmeep.meepedia.data.CommandIndex.Cmd;
import de.lordmeep.meepedia.data.MeepediaIndex;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Befehle: Übersicht (Suche nach Aufgabe, Beliebte, Themen, Grundlagen) und Befehlsseite mit Baukasten. Der Baukasten
 * folgt dem echten Befehlsbaum des Spiels: jede Stelle bekommt das passende Eingabefeld, und das Spiel prüft die Zeile.
 */
public final class CommandsView {
    private CommandsView() {}

    /** Farben der Teile einer Befehlszeile (Baukasten und Schreibweise) */
    private static final int[] PART = {0x86efac, 0x67e8f9, 0xfcd34d, 0xc4b5fd, 0xf9a8d4, 0xfdba74, 0x93c5fd, 0xa7f3d0};
    private static final int LINK = 0x7dd3fc;

    public static final class Step {
        final CommandNode<CommandSourceStack> node;
        final TextField tf;

        /** Bereich (1..5) als zwei Felder; Text mit Farbe und Stil */
        final boolean range, comp;
        final TextField lo = new TextField("", "lowest", 12), hi = new TextField("", "highest", 12);
        String color;
        boolean colorOpen;
        final java.util.Set<String> styles = new java.util.LinkedHashSet<>();

        Step(CommandNode<CommandSourceStack> node, String value) {
            this.node = node;
            String t = node instanceof ArgumentCommandNode<?, ?> a ? CommandIndex.typeName(a.getType()) : "";
            this.range = t.equals("RangeArgument");
            this.comp = t.equals("ComponentArgument");
            this.tf = node instanceof ArgumentCommandNode<?, ?> ? new TextField(value, comp ? "Type your text…" : "<" + node.getName() + ">", 400) : null;
        }

        private static String esc(String v) {
            return v.replace("\\", "\\\\").replace("\"", "\\\"");
        }

        /** nur bei Items: Verzauberungen {ID, Stufe} und eigener Name */
        final List<String[]> ench = new ArrayList<>();
        /** Verzauberungen mit eigener Stufe (Eingabefeld statt Durchklicken), ID → Feld */
        final Map<String, TextField> enchTf = new java.util.HashMap<>();

        /** Stufe einer Verzauberung: eigene Eingabe (1–255) oder die durchgeklickte */
        String level(String[] x) {
            TextField t = enchTf.get(x[0]);
            if (t == null) return x[1];
            try {
                return Integer.toString(Math.max(1, Math.min(255, Integer.parseInt(t.text.trim()))));
            } catch (NumberFormatException e) {
                return x[1];
            }
        }
        final TextField nameTf = new TextField("", "Custom name", 60);
        boolean nameOn;
        /** weitere Item-Daten (Komponenten) als „schlüssel=wert, …“ – über „+ More…“ dazu, Werte frei änderbar */
        final TextField compTf = new TextField("", "e.g. damage=100", 800);

        String value() {
            if (tf == null) return node.getName();
            if (range) {
                String a = lo.text.trim(), b = hi.text.trim();
                if (a.isEmpty() && b.isEmpty()) return tf.text.trim();
                if (a.equals(b)) return a;
                return a + ".." + b;
            }
            if (comp) {
                String v = tf.text;
                if (v.isBlank()) return "";
                String tv = v.trim();
                if (tv.startsWith("{") || tv.startsWith("[") || tv.startsWith("\"")) return tv;
                StringBuilder b = new StringBuilder("{\"text\":\"").append(esc(v)).append('"');
                if (color != null) b.append(",\"color\":\"").append(color).append('"');
                for (String st : styles) b.append(",\"").append(st).append("\":true");
                return b.append('}').toString();
            }
            String v = tf.text.trim();
            if (v.isEmpty() || v.contains("[")) return v;
            List<String> parts = new ArrayList<>();
            if (!ench.isEmpty()) {
                List<String> e = new ArrayList<>();
                for (String[] x : ench) e.add((x[0].startsWith("minecraft:") ? x[0].substring(10) : "\"" + x[0] + "\"") + ":" + level(x));
                // Bücher speichern Verzauberungen nur, sie wirken nicht selbst
                String comp = v.endsWith("enchanted_book") ? "stored_enchantments" : "enchantments";
                parts.add(comp + "={" + String.join(",", e) + "}");
            }
            if (nameOn && !nameTf.text.isBlank()) parts.add("custom_name=\"" + esc(nameTf.text.trim()) + "\"");
            for (String c : ItemData.split(compTf.text)) parts.add(c);
            return parts.isEmpty() ? v : v + "[" + String.join(",", parts) + "]";
        }
    }

    public static final class State {
        public String cmd;
        public final TextField search = new TextField("", "What do you want to do?  e.g. make it day, give diamonds, find a village", 80);
        /** linke Spalte der Übersicht: null = Beliebte, „all“ = A–Z, Thema-ID, „b:who“/„b:where“/„b:perm“ = Grundlagen */
        public String topic;
        public double listScroll, pageScroll;
        double listH, pageH, listView, pageView;
        double[] listBox, pageBox;
        public final List<Step> steps = new ArrayList<>();
        /** offene Auswahlliste (≥ 0), für welchen Schritt, welche Art: „value“, „lit“ (Befehle/Wörter), „ench“ */
        public int popup = -1;
        int popStep;
        String popMode = "value";
        /** Vorschläge beim Tippen */
        int acStep = -1, acSel;
        List<String> acItems = List.of();
        final Map<Integer, double[]> fieldPos = new java.util.HashMap<>();
        public final TextField popSearch = new TextField("", "Search…", 60);
        public double popScroll;
        double popTarget;
        long popT;
        String popAllKey, popQ;
        List<String[]> popAll = List.of(), popFiltered = List.of();
        double[] popBox;
        List<String[]> popItems = List.of();
        public long copiedAt;
        double builderH;

        public void resetSuggestion() {
            acSel = 0;
        }

        public void open(String name) {
            cmd = name;
            steps.clear();
            popup = -1;
            pageScroll = 0;
        }

        public String key() {
            StringBuilder b = new StringBuilder().append(cmd).append('|').append(topic).append('|').append(search.text).append('|')
                    .append(Math.round(listScroll)).append('|').append(Math.round(pageScroll)).append('|').append(popup).append(popSearch.text)
                    .append(Math.round(popScroll)).append('|').append(System.currentTimeMillis() - copiedAt < 1500);
            for (Step s : steps) b.append('|').append(s.node.getName()).append('=').append(s.value());
            b.append('|').append(acSel).append(popMode).append(popStep);
            return b.toString();
        }
    }

    /** Eingabefelder, die der Screen kennen muss (Klick → Fokus, Tippen) */
    public static Map<String, TextField> fields(State s) {
        Map<String, TextField> m = new LinkedHashMap<>();
        m.put("f:cmdsearch", s.search);
        if (s.cmd != null) {
            for (int i = 0; i < s.steps.size(); i++) {
                if (s.steps.get(i).tf != null) m.put("f:cb:" + i, s.steps.get(i).tf);
                if (s.steps.get(i).nameOn) m.put("f:cbn:" + i, s.steps.get(i).nameTf);
                if (!s.steps.get(i).compTf.text.isBlank()) m.put("f:cbc:" + i, s.steps.get(i).compTf);
                var st = s.steps.get(i);
                for (int k = 0; k < st.ench.size(); k++) {
                    TextField t = st.enchTf.get(st.ench.get(k)[0]);
                    if (t != null) m.put("f:cbe:" + i + ":" + k, t);
                }
                if (s.steps.get(i).range) {
                    m.put("f:cbl:" + i, s.steps.get(i).lo);
                    m.put("f:cbh:" + i, s.steps.get(i).hi);
                }
            }
            if (s.popup >= 0) m.put("f:cbpop", s.popSearch);
        }
        return m;
    }

    // ================================================================== Übersicht

    public static void overview(Ui u, MeepediaView.Model m, double x, double top, double w, double vh) {
        State s = m.cmds;
        MeepediaIndex idx = m.index;
        List<Cmd> all = CommandIndex.all(idx);
        double rw = 292, gap = 16, lw = w - rw - gap;
        u.text("Commands", x, top + 2, Fonts.display(24), c(TEXT_BRIGHT));
        u.text("Find the command for what you want to do, then build it with a few clicks.", x, top + 34, Fonts.inter(Fonts.REGULAR, 13), c(MUTED));
        double y = top + 62;

        // Kann ich hier Befehle nutzen?
        Boolean any = CommandIndex.inWorld() ? CommandIndex.usable("gamemode") : null;
        int usable = 0, mods = 0;
        for (Cmd c : all) {
            if (Boolean.TRUE.equals(CommandIndex.usable(c.name()))) usable++;
            if (!c.origin().equals("minecraft")) mods++;
        }
        String msg;
        int col;
        if (any == null) {
            msg = "You're in the main menu. In a world, Meepedia shows which commands you can use there.";
            col = 0x93c5fd;
        } else if (any) {
            msg = "Commands are on here. You can use " + usable + " commands" + (mods > 0 ? ", including " + mods + " from mods or the server." : ".");
            col = 0x4ade80;
        } else {
            msg = "Commands are off here. You can still use " + usable + " simple ones, like /msg and /list.";
            col = 0xfcd34d;
        }
        u.rr(x, y, lw, 38, 12, c(col, 0.07f));
        u.strokeRr(x, y, lw, 38, 12, c(col, 0.25f));
        u.drawIcon(any == null ? "info" : any ? "check" : "lock", x + 13, y + 11, 16, c(col), 2f);
        u.textMid(u.fit(msg, Fonts.inter(Fonts.MEDIUM, 12.5f), lw - 50), x + 38, y + 19, Fonts.inter(Fonts.MEDIUM, 12.5f), c(SOFT));
        y += 50;
        u.textField("f:cmdsearch", x, y, lw, 46, s.search, Fonts.inter(Fonts.MEDIUM, 14), null, 0, 42);
        u.drawIcon("search", x + 14, y + 14, 18, c(MUTED), 2f);
        y += 60;

        double listTop = y, listBot = vh - 18;
        s.listBox = new double[]{x, listTop, lw, listBot - listTop};
        s.listView = listBot - listTop;
        Shape keep = u.g.getClip();
        Rectangle2D view = new Rectangle2D.Double(x - 4, listTop - 2, lw + 8, listBot - listTop + 2);
        u.g.clip(view);
        s.listScroll = u.scrollFor("cmdlist", s.listScroll);
        double cy = listTop - snap(u, s.listScroll);
        if (!s.search.text.isBlank()) cy = results(u, s, idx, x, cy, lw, view);
        else if (s.topic == null) cy = popular(u, all, x, cy, lw, view);
        else if (s.topic.startsWith("b:")) cy = basics(u, s.topic.substring(2), x, cy, lw, view);
        else cy = topicList(u, s, all, x, cy, lw, view);
        u.g.setClip(keep);
        s.listH = cy + snap(u, s.listScroll) - listTop;
        if (s.listH > s.listView) u.scrollbar("cmdlist", x + lw + 3, listTop, s.listView, s.listH, s.listScroll, s.listH - s.listView, 4, false);

        // rechte Spalte
        double rx = x + lw + gap, ry = top + 62;
        ry = topics(u, s, all, rx, ry, rw);
        basicsCard(u, s, rx, ry + 12, rw);
    }

    private static double sectionLabel(Ui u, String t, String hint, double x, double y) {
        u.text(t, x, y, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
        if (hint != null) u.text(hint, x + u.width(t, Fonts.inter(Fonts.SEMIBOLD, 11.5f)) + 12, y + 1, Fonts.inter(Fonts.REGULAR, 12), c(DIM));
        return y + 24;
    }

    private static void hitIn(Ui u, String id, double x, double y, double w, double h, double r, Rectangle2D view) {
        double y0 = Math.max(y, view.getY()), y1 = Math.min(y + h, view.getMaxY());
        if (y1 > y0) u.hit(id, x, y0, w, y1 - y0, r);
    }

    private static double popular(Ui u, List<Cmd> all, double x, double y, double w, Rectangle2D view) {
        y = sectionLabel(u, "POPULAR", "Click to open · copy icon copies the command", x, y);
        List<Cmd> pop = new ArrayList<>();
        for (Cmd c : all) if (c.info() != null && c.info().popular != null) pop.add(c);
        double cw = (w - 10) / 2, ch = 64;
        Map<String, String> icons = Map.of("time", "clock", "weather", "rain", "give", "box", "teleport", "route", "gamemode", "star", "gamerule", "heart",
                "locate", "search", "spawnpoint", "home");
        for (int i = 0; i < pop.size(); i++) {
            Cmd c = pop.get(i);
            double cx = x + (i % 2) * (cw + 10), cy = y + (i / 2) * (ch + 10);
            String id = "cmd:open:" + c.name();
            float hp = u.hp(id);
            int col = PART[i % PART.length];
            u.rr(cx, cy, cw, ch, 14, c(0xffffff, 0.035f + 0.03f * hp));
            u.strokeRr(cx, cy, cw, ch, 14, c(0xffffff, 0.08f + 0.06f * hp));
            u.rr(cx + 14, cy + 14, 36, 36, 10, c(col, 0.12f));
            u.drawIcon(icons.getOrDefault(c.name(), "code"), cx + 23, cy + 23, 18, c(col), 2f);
            u.text(c.info().popular, cx + 62, cy + 13, Fonts.inter(Fonts.SEMIBOLD, 13.5f), c(TEXT_BRIGHT));
            String ex = c.info().examples.isEmpty() ? "/" + c.name() : c.info().examples.get(0)[0];
            u.text(u.fit(ex, Fonts.mono(true, 12), cw - 110), cx + 62, cy + 35, Fonts.mono(true, 12), c(LINK));
            hitIn(u, id, cx, cy, cw - 44, ch, 14, view);
            String cid = "cmd:copy:" + ex;
            float cp = u.hp(cid);
            u.drawIcon("copy", cx + cw - 32, cy + ch / 2 - 8, 16, c(cp > 0 ? TEXT_BRIGHT : DIM), 2f);
            hitIn(u, cid, cx + cw - 42, cy + 12, 36, ch - 24, 8, view);
        }
        return y + ((pop.size() + 1) / 2) * (ch + 10);
    }

    private static double row(Ui u, Cmd c, double x, double y, double w, Rectangle2D view, String why) {
        String id = "cmd:open:" + c.name();
        float hp = u.hp(id);
        double h = 50;
        if (hp > 0) u.rr(x, y, w, h - 4, 10, c(0xffffff, 0.05f * hp));
        Font nf = Fonts.mono(true, 13.5f);
        String nm = "/" + c.name();
        u.text(nm, x + 12, y + 7, nf, c(LINK));
        double bx = x + 18 + u.width(nm, nf);
        Boolean ok = CommandIndex.usable(c.name());
        if (!c.origin().equals("minecraft")) bx = badge(u, c.origin().equals("server") ? "Server" : "Mod", 0xc4b5fd, bx, y + 6) + 6;
        if (Boolean.FALSE.equals(ok)) badge(u, "Not here", 0xfcd34d, bx, y + 6);
        String d = why != null ? "“" + why + "” · " + c.desc() : c.desc();
        u.text(u.fit(d, Fonts.inter(Fonts.REGULAR, 12), w - 40), x + 12, y + 27, Fonts.inter(Fonts.REGULAR, 12), c(MUTED));
        u.drawIcon("chevron-right", x + w - 24, y + 16, 14, c(DIM), 2f);
        hitIn(u, id, x, y, w, h - 4, 10, view);
        return y + h;
    }

    private static double badge(Ui u, String t, int col, double x, double y) {
        Font f = Fonts.inter(Fonts.SEMIBOLD, 10.5f);
        double w = u.width(t, f) + 14;
        u.rr(x, y, w, 19, 9.5, c(col, 0.12f));
        u.strokeRr(x, y, w, 19, 9.5, c(col, 0.35f));
        u.textMid(t, x + 7, y + 9.5, f, c(col));
        return x + w;
    }

    private static double results(Ui u, State s, MeepediaIndex idx, double x, double y, double w, Rectangle2D view) {
        var found = CommandIndex.search(idx, s.search.text);
        y = sectionLabel(u, found.isEmpty() ? "NOTHING FOUND" : found.size() + (found.size() == 1 ? " COMMAND" : " COMMANDS"), found.isEmpty() ? "Try other words, like “day” or “teleport”" : "Enter opens the first one", x, y);
        for (var f : found) y = row(u, f.cmd(), x, y, w, view, f.why());
        return y;
    }

    private static double topicList(Ui u, State s, List<Cmd> all, double x, double y, double w, Rectangle2D view) {
        String t = s.topic;
        String title = t.equals("all") ? "ALL COMMANDS A–Z" : CommandIndex.categoryName(t).toUpperCase(Locale.ROOT);
        String bid = "cmd:topic:";
        float hp = u.hp(bid);
        u.drawIcon("arrow-left", x, y - 1, 14, c(hp > 0 ? TEXT_BRIGHT : MUTED), 2f);
        u.text("Popular", x + 20, y, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(hp > 0 ? TEXT_BRIGHT : MUTED));
        u.hit(bid, x - 4, y - 5, 80, 22, 6);
        y = sectionLabel(u, title, null, x + 100, y) + 2;
        for (Cmd c : all) {
            if (!t.equals("all") && !c.category().equals(t)) continue;
            y = row(u, c, x, y, w, view, null);
        }
        return y;
    }

    private static double topics(Ui u, State s, List<Cmd> all, double x, double y, double w) {
        List<String[]> cats = new ArrayList<>(CommandIndex.categories());
        boolean anyMods = false;
        for (Cmd c : all) if (c.category().equals("mods")) anyMods = true;
        if (anyMods) cats.add(new String[]{"mods", "From mods & plugins"});
        double h = 46 + cats.size() * 32;
        u.rr(x, y, w, h, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, y, w, h, 16, c(0xffffff, 0.08f));
        u.text("BY TOPIC", x + 16, y + 15, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
        String az = "cmd:topic:all";
        float ap = u.hp(az);
        Font af = Fonts.inter(Fonts.SEMIBOLD, 12);
        u.textRight("A–Z list", x + w - 16, y + 14, af, c(ap > 0 ? 0xbae6fd : LINK));
        u.hit(az, x + w - 80, y + 8, 70, 24, 6);
        double ry = y + 38;
        for (String[] cat : cats) {
            int n = 0;
            StringBuilder ex = new StringBuilder();
            for (Cmd c : all) if (c.category().equals(cat[0])) {
                if (n < 3) ex.append(n == 0 ? "" : ", ").append(c.name());
                n++;
            }
            String id = "cmd:topic:" + cat[0];
            boolean on = cat[0].equals(s.topic);
            float hp = u.hp(id);
            if (on || hp > 0) u.rr(x + 6, ry, w - 12, 30, 9, on ? c(Theme.accent().c1(), 0.14f) : c(0xffffff, 0.05f * hp));
            u.textMid(cat[1], x + 16, ry + 15, Fonts.inter(Fonts.SEMIBOLD, 13), c(TEXT_BRIGHT));
            double nw = u.width(cat[1], Fonts.inter(Fonts.SEMIBOLD, 13));
            u.textMid(u.fit(ex + (n > 3 ? " …" : ""), Fonts.inter(Fonts.REGULAR, 11.5f), w - 90 - nw), x + 26 + nw, ry + 15.5, Fonts.inter(Fonts.REGULAR, 11.5f), c(DIM));
            u.textRight(Integer.toString(n), x + w - 34, ry + 7, Fonts.inter(Fonts.SEMIBOLD, 12), c(MUTED));
            u.drawIcon("chevron-right", x + w - 28, ry + 8, 14, c(DIM), 2f);
            u.hit(id, x + 6, ry, w - 12, 30, 9);
            ry += 32;
        }
        return y + h;
    }

    private static final String[][] BASICS = {
            {"who", "target", "Who? @p @a @s @e", "Pick players and mobs"},
            {"where", "pin", "Where? ~ and ^", "Relative coordinates"},
            {"perm", "shield", "Can I use this?", "Commands on, operator levels"}};

    private static void basicsCard(Ui u, State s, double x, double y, double w) {
        double h = 40 + BASICS.length * 48;
        u.rr(x, y, w, h, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, y, w, h, 16, c(0xffffff, 0.08f));
        u.text("BASICS", x + 16, y + 15, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
        double ry = y + 36;
        for (String[] b : BASICS) {
            String id = "cmd:topic:b:" + b[0];
            boolean on = ("b:" + b[0]).equals(s.topic);
            float hp = u.hp(id);
            u.rr(x + 10, ry, w - 20, 42, 10, on ? c(Theme.accent().c1(), 0.14f) : c(0xffffff, 0.03f + 0.04f * hp));
            u.drawIcon(b[1].equals("target") ? "cursor" : b[1], x + 22, ry + 13, 16, c(0x93c5fd), 2f);
            u.text(b[2], x + 48, ry + 6, Fonts.inter(Fonts.SEMIBOLD, 12.5f), c(TEXT_BRIGHT));
            u.text(b[3], x + 48, ry + 23, Fonts.inter(Fonts.REGULAR, 11), c(MUTED));
            u.drawIcon("chevron-right", x + w - 32, ry + 14, 14, c(DIM), 2f);
            u.hit(id, x + 10, ry, w - 20, 42, 10);
            ry += 48;
        }
    }

    private static double basics(Ui u, String which, double x, double y, double w, Rectangle2D view) {
        String bid = "cmd:topic:";
        float hp = u.hp(bid);
        u.drawIcon("arrow-left", x, y - 1, 14, c(hp > 0 ? TEXT_BRIGHT : MUTED), 2f);
        u.text("Popular", x + 20, y, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(hp > 0 ? TEXT_BRIGHT : MUTED));
        u.hit(bid, x - 4, y - 5, 80, 22, 6);
        y += 30;
        String[][] rows;
        String title, lead;
        switch (which) {
            case "who" -> {
                title = "Who? Target selectors";
                lead = "Instead of a player name you can write a selector. It picks players or mobs for you.";
                rows = new String[][]{{"@s", "Yourself (whoever runs the command)"}, {"@p", "The nearest player"}, {"@a", "All players"}, {"@r", "A random player"},
                        {"@e", "All entities: players, mobs, items, minecarts …"}, {"@n", "The nearest entity"},
                        {"@e[type=cow]", "Only cows"}, {"@e[distance=..10]", "Only within 10 blocks"}, {"@a[limit=1,sort=random]", "One random player"},
                        {"@e[type=item]", "Items lying on the ground"}};
            }
            case "where" -> {
                title = "Where? Coordinates";
                lead = "Coordinates are X (east/west), Y (up/down) and Z (south/north). You can write them three ways:";
                rows = new String[][]{{"100 64 -20", "Exact: this spot in the world"}, {"~ ~ ~", "Where you are right now"}, {"~ ~5 ~", "5 blocks above you"},
                        {"~-3 ~ ~", "3 blocks to the west"}, {"^ ^ ^5", "5 blocks in front of you, wherever you look"}, {"^2 ^ ^", "2 blocks to your left"}};
            }
            default -> {
                title = "Can I use this?";
                lead = "Most commands need commands turned on. Some are always allowed.";
                rows = new String[][]{{"Singleplayer", "Turn on commands (cheats) when creating the world, or open to LAN with commands on"},
                        {"Level 0", "Everyone: /msg, /list, /me, /random, /trigger, /help"},
                        {"Level 2", "Operators: almost all game commands like /give, /tp, /time"},
                        {"Level 3", "Moderators: /kick, /ban, /op, /whitelist"},
                        {"Level 4", "Server owners: /stop, /save-all, /publish"}};
            }
        }
        u.text(title, x, y, Fonts.display(18), c(TEXT_BRIGHT));
        y = wrap(u, lead, x, y + 30, w, 12.5f, c(SOFT)) + 8;
        Font kf = Fonts.mono(true, 13);
        double kw = 0;
        for (String[] r : rows) kw = Math.max(kw, u.width(r[0], kf));
        kw = Math.min(kw + 24, 230);
        for (String[] r : rows) {
            u.rr(x, y, w, 1, 0, c(0xffffff, 0.06f));
            u.text(r[0], x + 4, y + 10, kf, c(which.equals("perm") ? TEXT_BRIGHT : LINK));
            double ny = wrap(u, r[1], x + kw, y + 10, w - kw, 12.5f, c(SOFT));
            y = Math.max(y + 36, ny + 8);
        }
        return y;
    }

    // ================================================================== Befehlsseite

    /** Breite der zugeklappten rechten Spalte */
    static final double SLIM_W = 84;
    /** 1 = rechte Spalte offen, 0 = zugeklappt (die Bereichsleiste links ist dann offen) */
    public static float asideP = 1f;

    public static void page(Ui u, MeepediaView.Model m, double x, double top, double w, double vh) {
        State s = m.cmds;
        MeepediaIndex idx = m.index;
        String name = CommandIndex.canonical(s.cmd);
        Cmd cmd = null;
        for (Cmd c : CommandIndex.all(idx)) if (c.name().equals(name)) cmd = c;
        CommandNode<CommandSourceStack> node = CommandIndex.node(idx, name);
        var info = cmd == null ? null : cmd.info();

        // Kopf
        u.rr(x, top, 46, 46, 13, c(0x67e8f9, 0.14f));
        u.drawIcon("code", x + 13, top + 13, 20, c(0x67e8f9), 2f);
        Font hf = Fonts.mono(true, 24);
        u.text("/" + name, x + 60, top + 1, hf, c(TEXT_BRIGHT));
        double bx = x + 72 + u.width("/" + name, hf);
        Boolean ok = CommandIndex.usable(name);
        if (cmd != null && !cmd.origin().equals("minecraft")) bx = badge(u, cmd.origin().equals("server") ? "From the server" : "From " + cmd.modName(), 0xc4b5fd, bx, top + 6) + 8;
        if (info != null) bx = badge(u, info.op == 0 ? "Everyone can use it" : "Needs commands on", info.op == 0 ? 0x86efac : 0xfcd34d, bx, top + 6) + 8;
        if (cmd != null) badge(u, CommandIndex.categoryName(cmd.category()), 0x93c5fd, bx, top + 6);
        u.text(u.fit(cmd == null ? "This command doesn't exist here." : cmd.desc(), Fonts.inter(Fonts.REGULAR, 13), w - 60), x + 60, top + 31, Fonts.inter(Fonts.REGULAR, 13), c(MUTED));

        float q = 1f - Math.max(0f, Math.min(1f, asideP)); // 0 = rechte Spalte offen, 1 = schmal (Leiste links offen)
        double rw = 292 - (292 - SLIM_W) * q, gap = 16, lw = w - rw - gap;
        double by = top + 62, bh = vh - 18 - by;
        s.pageBox = new double[]{x, by, lw, bh};
        s.pageView = bh;
        Shape keep = u.g.getClip();
        Rectangle2D view = new Rectangle2D.Double(x - 4, by, lw + 8, bh);
        u.g.clip(view);
        s.pageScroll = u.scrollFor("cmdpage", s.pageScroll);
        double y = by - snap(u, s.pageScroll);
        if (node != null) y = builder(u, s, idx, name, node, x, y, lw, view) + 18;
        else y = syntaxOnly(u, name, x, y, lw) + 18;
        y = written(u, idx, name, info, x, y, lw) + 14;
        if (info != null && !info.examples.isEmpty()) y = examples(u, idx, info, x, y, lw, view) + 10;
        u.g.setClip(keep);
        s.pageH = y + snap(u, s.pageScroll) - by;
        if (s.pageH > s.pageView) u.scrollbar("cmdpage", x + lw + 4, by, s.pageView, s.pageH, s.pageScroll, s.pageH - s.pageView, 4, false);
        double sx = x + lw + gap;
        if (q < 0.5f) {
            // rutscht nach rechts hinaus: in voller Breite zeichnen, rechts abschneiden
            Shape k2 = u.g.getClip();
            u.g.clip(new Rectangle2D.Double(sx - 2, 0, rw + 4, vh));
            side(u, cmd, ok, sx, by, 292);
            u.g.setClip(k2);
        } else {
            float hp = u.hp("ore:railclose");
            double h = 120;
            u.rr(sx, by, rw, h, 16, c(0x0d1117, 0.78f + 0.08f * hp));
            u.strokeRr(sx, by, rw, h, 16, c(0xffffff, 0.08f + 0.08f * hp));
            u.drawIcon("code", sx + rw / 2 - 12, by + 26, 24, c(0x67e8f9), 2f);
            u.drawIcon("chevron-left", sx + rw / 2 - 9, by + 78, 18, c(hp > 0 ? TEXT_BRIGHT : DIM), 2.2f);
            u.hit("ore:railclose", sx, by, rw, h, 16);
        }
        if (node != null && s.popup < 0) autocomplete(u, s, idx, name);
        else s.acStep = -1;
        if (node != null && s.popup >= 0) popup(u, s, idx, name, node);
    }

    private static double card(Ui u, double x, double y, double w, double h) {
        u.rr(x, y, w, h, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, y, w, h, 16, c(0xffffff, 0.08f));
        return y;
    }

    private static double syntaxOnly(Ui u, String name, double x, double y, double w) {
        card(u, x, y, w, 64);
        u.drawIcon("info", x + 16, y + 22, 18, c(0xc4b5fd), 2f);
        boolean vanilla = CommandIndex.infos().containsKey(name);
        u.text("No builder for this one", x + 46, y + 13, Fonts.inter(Fonts.SEMIBOLD, 13.5f), c(TEXT_BRIGHT));
        u.text(vanilla ? "Meepedia couldn't read this command from your game." : "It comes from the server or a mod, so Meepedia only knows how it's written.", x + 46, y + 33, Fonts.inter(Fonts.REGULAR, 12), c(MUTED));
        return y + 64;
    }

    // ------------------------------------------------------------------ Baukasten

    /** Kurze Erklärungen für feste Wörter in Befehlen (set, add, run …) */
    private static final Map<String, String> LIT = new java.util.HashMap<>();

    static {
        String[][] l = {{"set", "Set it to a new value"}, {"add", "Add to it, or add something new"}, {"remove", "Take something away"}, {"query", "Only show the current value"},
                {"get", "Only show the current value"}, {"clear", "Remove everything"}, {"list", "Show a list"}, {"give", "Give it"}, {"take", "Take it away"},
                {"grant", "Give it to the player"}, {"revoke", "Take it away from the player"}, {"start", "Start it"}, {"stop", "Stop it"},
                {"enable", "Turn it on"}, {"disable", "Turn it off"}, {"on", "Turn it on"}, {"off", "Turn it off"}, {"reset", "Back to the default"},
                {"modify", "Change a setting"}, {"join", "Join it"}, {"leave", "Leave it"}, {"empty", "Remove all members"}, {"info", "Show details"},
                {"day", "Morning: 1000"}, {"noon", "Midday: 6000"}, {"night", "Night: 13000"}, {"midnight", "Midnight: 18000"},
                {"daytime", "Time of day, 0 to 24000"}, {"gametime", "Ticks since the world started"},
                {"clear", "Remove everything"}, {"rain", "Rain (snow in cold places)"}, {"thunder", "Thunderstorm"},
                {"structure", "A structure like a village or stronghold"}, {"biome", "A biome like a desert"}, {"poi", "A point of interest like a bed or bell"},
                {"replace", "Only replace some blocks"}, {"destroy", "Break blocks like a player, with drops"}, {"keep", "Only fill air"},
                {"hollow", "A box with air inside"}, {"outline", "Only the outside, keep the inside"}, {"strict", "Don't update neighbours"},
                {"run", "Run another command"}, {"if", "Only go on if something is true"}, {"unless", "Only go on if something is false"},
                {"as", "Run it as someone else (@s becomes them)"}, {"at", "Run it at someone's position"},
                {"store", "Save the result in a score or data"}, {"positioned", "Run it at a different place"},
                {"rotated", "Run it with a different facing"}, {"facing", "Run it facing a point or entity"}, {"align", "Snap the position to the block grid"},
                {"anchored", "Use the feet or the eyes as the position"}, {"in", "Run it in another dimension"},
                {"summon", "Spawn an entity and run as it"}, {"on", "Run as a related entity, like a rider or owner"},
                {"entity", "A player or mob"}, {"block", "A block"}, {"storage", "A data storage"}, {"score", "A scoreboard score"},
                {"blocks", "Compare two areas of blocks"}, {"data", "Check data"}, {"predicate", "A data pack condition"}, {"loaded", "Is that place loaded?"},
                {"dimension", "In which dimension"}, {"items", "Items in a slot"}, {"function", "A data pack function"},
                {"base", "The normal value"}, {"modifier", "A bonus on top"}, {"value", "Show the final value"},
                {"objectives", "Score types"}, {"players", "Scores of players"}, {"setdisplay", "Show it in the sidebar or tab list"},
                {"mount", "Get on"}, {"dismount", "Get off"}, {"facing", "Look at a point or entity"}};
        for (String[] e : l) LIT.putIfAbsent(e[0], e[1]);
    }

    /** Erklärungen für feste Wörter in einem bestimmten Befehl („time query“ …) – gehen vor den allgemeinen */
    private static final Map<String, String> CTX = new java.util.HashMap<>();

    static {
        String[][] l = {
                {"time set", "Jump to a time of day"}, {"time add", "Move time forward by an amount"},
                {"time query", "Show a time in chat. Nothing changes"}, {"time pause", "Freeze the time where it is"},
                {"time resume", "Let time run again after a pause"}, {"time rate", "Make time run faster or slower"},
                {"time of", "Use a different clock than the normal one"}, {"time time", "The time of day, 0 to 24000"},
                {"time daytime", "The time of day, 0 to 24000"}, {"time gametime", "How many ticks the world has existed"},
                {"time day", "How many days have passed"}, {"time timeline", "Where a timeline (like the day cycle) is right now"},
                {"time repetition", "How many times the timeline has started over"},
                {"save-all flush", "Save everything and wait until it's really on the disk. Can lag for a moment"},
                {"save-on", "Turn automatic saving back on"}, {"save-off", "Stop automatic saving"},
                {"datapack enable", "Turn a data pack on"}, {"datapack disable", "Turn a data pack off"},
                {"datapack list", "Show all data packs"}, {"datapack create", "Make a new, empty data pack in this world"},
                {"datapack available", "Only packs that are off"}, {"datapack enabled", "Only packs that are on"},
                {"datapack first", "Load it first. Other packs win when they change the same thing"},
                {"datapack last", "Load it last. It wins when packs change the same thing"},
                {"datapack before", "Load it just before another pack"}, {"datapack after", "Load it just after another pack"},
                {"advancement grant", "Give advancements"}, {"advancement revoke", "Take advancements away"},
                {"advancement only", "Just this one advancement"}, {"advancement from", "This one and all that come after it"},
                {"advancement until", "This one and all that lead up to it"}, {"advancement through", "This one, all before it and all after it"},
                {"advancement everything", "Every advancement at once"},
                {"recipe give", "Unlock recipes in the recipe book"}, {"recipe take", "Lock recipes again"}, {"recipe *", "All recipes at once"},
                {"data merge", "Add tags or change their values"}, {"data get", "Show a value in chat. Nothing changes"},
                {"data remove", "Delete a tag"}, {"data modify", "Change a value: set, add to a list, copy from somewhere"},
                {"data entity", "A player or mob"}, {"data block", "A block with data, like a chest or sign"}, {"data storage", "A data storage only commands can see"},
                {"data set", "Replace the value"}, {"data append", "Add to the end of a list"}, {"data prepend", "Add to the start of a list"},
                {"data insert", "Add into a list at a position"}, {"data from", "Copy the value from somewhere else"},
                {"data value", "Type the value yourself"}, {"data string", "Copy it as text"},
                {"function arguments", "Pass values written right here, like {amount:5}"},
                {"function with", "Take the values from a block, mob or storage"},
                {"item replace", "Put an item into a slot"}, {"item modify", "Change the item in a slot with an item modifier"},
                {"item with", "Use this item"}, {"item from", "Copy the item from another slot"},
                {"loot give", "Put the loot into a player's inventory"}, {"loot insert", "Put the loot into a container"},
                {"loot spawn", "Drop the loot on the ground"}, {"loot replace", "Put the loot into slots, replacing what's there"},
                {"loot fish", "What fishing here would give"}, {"loot loot", "Roll a loot table"},
                {"loot kill", "What killing this mob would drop"}, {"loot mine", "What breaking this block would drop"},
                {"loot mainhand", "Use the item in your main hand"}, {"loot offhand", "Use the item in your off hand"}, {"loot tool", "Use a tool you name"},
                {"effect give", "Give an effect"}, {"effect clear", "Remove effects"}, {"effect infinite", "Lasts until it's removed"},
                {"random value", "Roll a number and show it only to you"}, {"random roll", "Roll a number and tell everyone"},
                {"random reset", "Start a named sequence over"},
                {"weather clear", "Sunny"}, {"weather rain", "Rain, snow in cold places"}, {"weather thunder", "Thunderstorm"},
                {"difficulty peaceful", "No hostile mobs, health comes back"}, {"difficulty easy", "Mobs do less damage"},
                {"difficulty normal", "The normal game"}, {"difficulty hard", "Mobs hit harder, hunger can kill"},
                {"experience add", "Give XP"}, {"experience set", "Set XP to an amount"}, {"experience query", "Show how much XP someone has"},
                {"experience points", "Single XP points"}, {"experience levels", "Whole levels"},
                {"scoreboard objectives", "Create and manage score types"}, {"scoreboard players", "Change the scores of players"},
                {"scoreboard setdisplay", "Show a score in the sidebar, tab list or below names"},
                {"scoreboard operation", "Do math with two scores"}, {"scoreboard enable", "Let a player use /trigger"},
                {"scoreboard display", "Change how a score is shown"},
                {"team add", "Make a new team"}, {"team remove", "Delete a team"}, {"team empty", "Remove all members"},
                {"team join", "Put players into a team"}, {"team leave", "Take players out of their team"},
                {"team list", "Show teams or members"}, {"team modify", "Change a team setting, like color or friendly fire"},
                {"bossbar add", "Make a new boss bar"}, {"bossbar set", "Change a boss bar"}, {"bossbar get", "Show a boss bar value"},
                {"worldborder set", "Set the border size"}, {"worldborder add", "Make the border bigger or smaller"},
                {"worldborder center", "Move the middle of the border"}, {"worldborder damage", "Damage for players outside"},
                {"worldborder warning", "When players get a red warning"}, {"worldborder get", "Show the border size"},
                {"forceload add", "Keep chunks loaded even with no one near"}, {"forceload remove", "Let chunks unload again"},
                {"forceload query", "Show which chunks are kept loaded"},
                {"schedule function", "Run a function later"}, {"schedule clear", "Cancel a planned function"},
                {"schedule append", "Plan it, even if it's already planned"}, {"schedule replace", "Plan it and cancel the earlier plan"},
                {"tag add", "Give an entity a tag"}, {"tag remove", "Take a tag away"}, {"tag list", "Show an entity's tags"},
                {"attribute get", "Show the final value"}, {"attribute base", "The normal value without bonuses"},
                {"attribute modifier", "Bonuses on top of the base value"},
                {"clone replace", "Copy everything"}, {"clone masked", "Copy everything except air"}, {"clone filtered", "Only copy one kind of block"},
                {"clone force", "Copy even if the areas overlap"}, {"clone move", "Copy, then clear the old area"}, {"clone normal", "Just copy"},
                {"fill replace", "Replace everything, or only one kind of block"}, {"fill destroy", "Break the old blocks with drops"},
                {"fill keep", "Only fill air"}, {"fill hollow", "A box with air inside"}, {"fill outline", "Only the outer walls"},
                {"fill strict", "Don't update blocks next to it"},
                {"setblock destroy", "Break the old block with drops"}, {"setblock keep", "Only if the spot is air"},
                {"setblock replace", "Just replace it"}, {"setblock strict", "Don't update blocks next to it"},
                {"title title", "Big text in the middle of the screen"}, {"title subtitle", "Smaller text under the title"},
                {"title actionbar", "Text above the hotbar"}, {"title times", "How long it fades in, stays and fades out"},
                {"title clear", "Remove the title now"}, {"title reset", "Back to normal fade times"},
                {"tick query", "Show how fast the game is running"}, {"tick rate", "Set ticks per second (normal: 20)"},
                {"tick freeze", "Stop the game, except players"}, {"tick unfreeze", "Let the game run again"},
                {"tick step", "Run a few ticks while frozen"}, {"tick sprint", "Run as fast as possible for a while"},
                {"place feature", "A tree, ore vein or similar"}, {"place structure", "A whole structure like a village"},
                {"place jigsaw", "Build from a jigsaw pool"}, {"place template", "A saved structure file"},
                {"locate structure", "Find the nearest structure, like a village"}, {"locate biome", "Find the nearest biome"},
                {"locate poi", "Find a point of interest, like a bed or bell"},
                {"ride mount", "Get on a mob or vehicle"}, {"ride dismount", "Get off"},
                {"trigger add", "Add to your trigger score"}, {"trigger set", "Set your trigger score"},
                {"whitelist on", "Only listed players can join"}, {"whitelist off", "Everyone can join"},
                {"whitelist add", "Allow a player"}, {"whitelist remove", "Remove a player"}, {"whitelist reload", "Read the list file again"},
                {"debug start", "Start measuring performance"}, {"debug stop", "Stop and save the report"},
                {"perf start", "Start a 10 second performance report"}, {"perf stop", "Stop the report early"},
                {"return run", "Return the result of another command"}, {"return fail", "Stop the function as failed"},
                {"damage at", "Where the damage comes from"}, {"damage by", "Which entity caused it"}, {"damage from", "Who was the source"},
                {"spreadplayers under", "Only place them below a height"},
                {"gamerule *", ""},
        };
        for (String[] e : l) CTX.put(e[0], e[1]);
    }

    /** Erklärung zu einem festen Wort. owner = Befehl, zu dem es gehört; Befehle nach „run“ erklären sich selbst. */
    private static String litDesc(MeepediaIndex idx, String owner, CommandNode<CommandSourceStack> n) {
        String w = n.getName();
        var d = CommandIndex.local(idx);
        if (d != null && d.getRoot().getChild(w) == n) {
            var info = CommandIndex.infos().get(CommandIndex.canonical(w));
            return info != null ? info.desc : null;
        }
        if ("gamerule".equals(owner)) {
            String g = CommandIndex.gameRule(w)[1];
            if (g != null) return g;
        }
        String c = CTX.get(owner + " " + w);
        if (c != null) return c;
        return LIT.get(w);
    }

    private static String ownerOf(State s, String name, int i, CommandNode<CommandSourceStack> root, MeepediaIndex idx) {
        var inf = infoFor(s, name, i, root, idx);
        return inf != null ? inf.name : name;
    }

    /** Erklärung zu einem Argument in einem bestimmten Befehl: Titel|Satz */
    private static final Map<String, String> ARGX = new java.util.HashMap<>();

    static {
        String[][] l = {
                {"random range", "Range|The lowest and highest number it can roll"},
                {"random sequence", "Sequence name|Optional. Any name you make up, like my:dice. The same name gives the same numbers again, so a roll can be repeated"},
                {"datapack name", "Data pack|The pack to turn on or off"}, {"datapack existing", "Other pack|The pack it should go before or after"},
                {"help command", "Command|The command you want help with"},
                {"function name", "Function|A function from a data pack, like mypack:start. # runs a whole group"},
                {"function path", "Data path|Where in the data the values are, like Inventory[0]"},
                {"loot loot_table", "Loot table|What can drop, like minecraft:chests/simple_dungeon"},
                {"item slots", "Slots|Which slots, like weapon.mainhand or hotbar.*"}, {"item slot", "Slot|Which slot, like weapon.mainhand or hotbar.0"},
                {"loot slot", "Slot|Which slot, like hotbar.0 or container.5"},
                {"advancement criterion", "Step|One part of the advancement (some have several)"},
                {"enchant level", "Level|At most the normal highest level of that enchantment"},
                {"effect amplifier", "Strength|0 = level I, 1 = level II … up to 255"},
                {"effect seconds", "Seconds|How long it lasts"},
                {"summon nbt", "Extras|Data in { }. Click the chips above to add some"},
                {"data nbt", "Data|Data in { }. Click the chips above to add some"},
                {"tellraw message", "Message|Type your text, then pick a color and style"},
                {"recipe recipe", "Recipe|Which recipe, like minecraft:diamond_sword"},
                {"advancement advancement", "Advancement|Which one, like Stone Age"},
        };
        for (String[] e : l) ARGX.put(e[0], e[1]);
    }

    /** Kinder eines Knotens; Weiterleitungen (z. B. /tp → /teleport, /execute … run) folgen */
    private static List<CommandNode<CommandSourceStack>> kids(CommandNode<CommandSourceStack> n) {
        CommandNode<CommandSourceStack> t = n.getRedirect() != null ? n.getRedirect() : n;
        return new ArrayList<>(t.getChildren());
    }

    /** Ein einziger Weg weiter und noch nicht fertig: gleich mitnehmen (auch durch Kurzformen wie /tp) */
    private static void autoAdvance(State s, MeepediaIndex idx, CommandNode<CommandSourceStack> root) {
        for (int guard = 0; guard < 12 && s.steps.size() < 30; guard++) {
            CommandNode<CommandSourceStack> last = s.steps.isEmpty() ? root : s.steps.get(s.steps.size() - 1).node;
            CommandNode<CommandSourceStack> eff = last.getRedirect() != null ? last.getRedirect() : last;
            if (last.getCommand() != null || eff.getCommand() != null && last.getRedirect() != null) return;
            var k = kids(last);
            if (k.size() != 1) return;
            add(s, idx, k.get(0));
        }
    }

    private static void add(State s, MeepediaIndex idx, CommandNode<CommandSourceStack> n) {
        s.steps.add(new Step(n, defaultValue(n)));
    }

    private static String defaultValue(CommandNode<CommandSourceStack> n) {
        if (!(n instanceof ArgumentCommandNode<?, ?> a)) return "";
        String t = a.getType().getClass().getSimpleName();
        var type = a.getType();
        return switch (t) {
            case "EntityArgument", "ScoreHolderArgument" -> "@s";
            case "BlockPosArgument", "Vec3Argument" -> "~ ~ ~";
            case "ColumnPosArgument", "Vec2Argument", "RotationArgument" -> "~ ~";
            case "BoolArgumentType" -> "true";
            case "IntegerArgumentType" -> Integer.toString(Math.max(((IntegerArgumentType) type).getMinimum(), Math.min(((IntegerArgumentType) type).getMaximum(), 1)));
            case "LongArgumentType" -> Long.toString(Math.max(((LongArgumentType) type).getMinimum(), Math.min(((LongArgumentType) type).getMaximum(), 1)));
            case "FloatArgumentType" -> fmt(Math.max(((FloatArgumentType) type).getMinimum(), Math.min(((FloatArgumentType) type).getMaximum(), 1f)));
            case "DoubleArgumentType" -> fmt(Math.max(((DoubleArgumentType) type).getMinimum(), Math.min(((DoubleArgumentType) type).getMaximum(), 1d)));
            case "TimeArgument" -> "1d";
            default -> "";
        };
    }

    /** Scroll-Wert auf ganze Bildschirmpixel runden – sonst springen Texte beim Scrollen gegen den Rest */
    public static double snap(Ui u, double v) {
        double k = u.g.getTransform().getScaleY();
        return k > 0 ? Math.round(v * k) / k : v;
    }

    private static boolean inGame() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.level != null;
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? Long.toString((long) d) : Double.toString(d);
    }

    private static String line(State s, String name, int upTo) {
        StringBuilder b = new StringBuilder("/").append(name);
        for (int i = 0; i < Math.min(upTo, s.steps.size()); i++) {
            String v = s.steps.get(i).value();
            b.append(' ').append(v.isEmpty() ? "<" + s.steps.get(i).node.getName() + ">" : v);
        }
        return b.toString();
    }

    public static String fullLine(State s) {
        return line(s, CommandIndex.canonical(s.cmd), used(s, null));
    }

    /** Leere Felder am Ende, die man weglassen darf (der Befehl ist davor schon fertig), zählen nicht mit */
    static int used(State s, CommandNode<CommandSourceStack> root) {
        int n = s.steps.size();
        while (n > 0) {
            Step st = s.steps.get(n - 1);
            if (st.tf == null || !st.value().isEmpty()) break;
            CommandNode<CommandSourceStack> prev = n >= 2 ? s.steps.get(n - 2).node : root;
            if (prev == null) break;
            CommandNode<CommandSourceStack> eff = prev.getRedirect() != null ? prev.getRedirect() : prev;
            if (prev.getCommand() == null && eff.getCommand() == null) break;
            n--;
        }
        return n;
    }

    /** Zu welchem Befehl gehört Schritt i? (nach /execute … run tp ist es /teleport) */
    private static CommandIndex.Info infoFor(State s, String name, int i, CommandNode<CommandSourceStack> root, MeepediaIndex idx) {
        var d = CommandIndex.local(idx);
        for (int k = Math.min(i, s.steps.size() - 1); k >= 0; k--) {
            CommandNode<CommandSourceStack> n = s.steps.get(k).node;
            if (n instanceof LiteralCommandNode<?> && d != null && d.getRoot().getChild(n.getName()) == n)
                return CommandIndex.infos().get(CommandIndex.canonical(n.getName()));
        }
        return CommandIndex.infos().get(name);
    }

    /** Erklärung zu einem Argument: Titel und Satz (aus den Befehlstexten, sonst nach Art des Arguments) */
    private static String[] explain(CommandIndex.Info info, CommandNode<CommandSourceStack> n) {
        String ax = info == null ? null : ARGX.get(info.name + " " + n.getName());
        if (ax != null) return ax.split("\\|", 2);
        if (info != null && info.args.containsKey(n.getName())) return new String[]{info.args.get(n.getName()).title(), info.args.get(n.getName()).desc()};
        if (n instanceof ArgumentCommandNode<?, ?> a) {
            String g = GENERIC.get(CommandIndex.typeName(a.getType()));
            if (g != null) {
                String[] p = g.split("\\|", 2);
                String own = pretty(n.getName());
                return new String[]{own.equalsIgnoreCase(p[0]) || own.length() <= 2 ? p[0] : own, p.length > 1 ? p[1] : ""};
            }
        }
        return new String[]{pretty(n.getName()), ""};
    }

    private static double builder(Ui u, State s, MeepediaIndex idx, String name, CommandNode<CommandSourceStack> root, double x, double y0, double w, Rectangle2D view) {
        autoAdvance(s, idx, root);
        int usedN = used(s, root);
        String full = line(s, name, usedN);
        String need = null;
        for (int i = 0; i < usedN && need == null; i++) {
            Step st = s.steps.get(i);
            if (st.tf != null && st.value().isEmpty()) need = explain(infoFor(s, name, i - 1, root, idx), st.node)[0];
        }
        String err = need != null ? "Still needed: " + need.toLowerCase(Locale.ROOT) : CommandIndex.check(idx, full);
        double pad = 16, ix = x + pad, iw = w - 2 * pad;
        double y = y0 + 14;
        card(u, x, y0, w, s.builderH > 0 ? s.builderH : 300);
        u.text("BUILD IT", ix, y, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
        boolean valid = err == null;
        String st = valid ? "Valid command" : err;
        int sc = valid ? 0x4ade80 : need != null ? 0x93c5fd : 0xfcd34d;
        Font sf = Fonts.inter(Fonts.SEMIBOLD, 12);
        st = u.fit(st, sf, iw - 120);
        u.textRight(st, ix + iw, y, sf, c(sc));
        u.drawIcon(valid ? "check" : need != null ? "info" : "alert", ix + iw - u.width(st, sf) - 20, y, 14, c(sc), 2f);
        y += 22;
        // fertige Zeile, farbig nach Teilen
        u.rr(ix, y, iw, 44, 11, c(0x000000, 0.35f));
        u.strokeRr(ix, y, iw, 44, 11, c(0xffffff, 0.08f));
        String head = "/" + name;
        // zu lange Zeilen etwas kleiner schreiben, damit man das Ende noch sieht
        StringBuilder all = new StringBuilder(head);
        for (int k = 0; k < s.steps.size(); k++) {
            String v = s.steps.get(k).value();
            all.append(' ').append(v.isEmpty() ? (k >= usedN ? "[<" : "<") + s.steps.get(k).node.getName() + (k >= usedN ? ">]" : ">") : v);
        }
        float fs = 15;
        while (fs > 10.5f && u.width(all.toString(), Fonts.mono(true, fs)) > iw - 30) fs -= 0.5f;
        Font lf = Fonts.mono(true, fs);
        double lx = ix + 14;
        Shape keep = u.g.getClip();
        u.g.clip(new Rectangle2D.Double(ix + 4, y, iw - 8, 44));
        double ty = y + 22 - fs * 0.62;
        u.text(head, lx, ty, lf, c(TEXT_BRIGHT));
        lx += u.width(head + " ", lf);
        int ci = 0;
        for (int k = 0; k < s.steps.size(); k++) {
            Step stp = s.steps.get(k);
            String v = stp.value();
            boolean ph = v.isEmpty();
            boolean opt = ph && k >= usedN;
            String t = ph ? (opt ? "[<" : "<") + stp.node.getName() + (opt ? ">]" : ">") : v;
            int col = stp.tf == null ? TEXT_BRIGHT : PART[ci++ % PART.length];
            u.text(t, lx, ty, lf, c(col, opt ? 0.3f : ph ? 0.45f : 1f));
            if (stp.tf != null && !ph) u.rr(lx, y + 33, u.width(t, lf), 2, 1, c(col, 0.4f));
            lx += u.width(t + " ", lf);
        }
        u.g.setClip(keep);
        y += 56;

        // eine Zeile je Schritt
        ci = 0;
        s.fieldPos.clear();
        for (int i = 0; i < s.steps.size(); i++) {
            Step stp = s.steps.get(i);
            CommandNode<CommandSourceStack> parent = i == 0 ? root : s.steps.get(i - 1).node;
            var sib = kids(parent);
            boolean choice = sib.size() > 1;
            if (stp.tf == null && !choice) continue; // fester Teil ohne Auswahl: nur in der Zeile oben
            int col = stp.tf == null ? 0x93c5fd : PART[ci % PART.length];
            if (stp.tf != null) ci++;
            y = stepRow(u, s, idx, name, root, i, stp, sib, col, ix, y, iw, view);
        }
        // wie geht es weiter?
        CommandNode<CommandSourceStack> last = s.steps.isEmpty() ? root : s.steps.get(s.steps.size() - 1).node;
        var next = kids(last);
        if (!next.isEmpty()) {
            boolean optional = last.getCommand() != null || last.getRedirect() != null && last.getRedirect().getCommand() != null;
            String lbl = optional ? "ADD MORE (OPTIONAL)" : "NEXT";
            u.text(lbl, ix, y + 8, Fonts.inter(Fonts.SEMIBOLD, 10.5f), c(optional ? DIM : 0x93c5fd));
            double cx = ix + LBL, cy = y;
            boolean allLit = next.stream().allMatch(n -> n instanceof LiteralCommandNode<?>);
            if (next.size() > 14 && allLit) {
                // z. B. /execute … run: alle Befehle – als Liste mit Erklärungen
                var dd = CommandIndex.local(idx);
                CommandNode<CommandSourceStack> effL = last.getRedirect() != null ? last.getRedirect() : last;
                String what = dd != null && effL == dd.getRoot() ? "Choose a command…"
                        : ownerOf(s, name, s.steps.size() - 1, root, idx).equals("gamerule") ? "Choose a game rule…" : "Choose one…";
                chipBtn(u, "cb:next:*", what, cx, cy, false, 0x93c5fd, view);
                y += 38;
            } else {
                CommandIndex.Info inf = infoFor(s, name, s.steps.size() - 1, root, idx);
                for (int k = 0; k < next.size(); k++) {
                    var n = next.get(k);
                    String t = n instanceof LiteralCommandNode<?> ? litLabel(n.getName()) : "+ " + explain(inf, n)[0].toLowerCase(Locale.ROOT);
                    double tw = u.width(t, Fonts.inter(Fonts.SEMIBOLD, 12)) + 22;
                    if (cx + tw > ix + iw) {
                        cx = ix + LBL;
                        cy += 36;
                    }
                    chipBtn(u, "cb:next:" + k, t, cx, cy, false, 0x93c5fd, view);
                    cx += tw + 6;
                }
                y = cy + 38;
                // Erklärung zum Wort, über dem die Maus ist
                String hv = u.f.hover;
                if (hv != null && hv.startsWith("cb:next:") && !hv.equals("cb:next:*")) {
                    int k = Integer.parseInt(hv.substring(8));
                    if (k < next.size()) {
                        var n = next.get(k);
                        String d = n instanceof LiteralCommandNode<?> ? litDesc(idx, inf == null ? name : inf.name, n) : explain(inf, n)[1];
                        if (d != null && !d.isEmpty()) {
                            u.text(u.fit(d, Fonts.inter(Fonts.REGULAR, 12), iw - LBL), ix + LBL, y - 4, Fonts.inter(Fonts.REGULAR, 12), c(MUTED));
                            y += 18;
                        }
                    }
                }
            }
        }
        y += 6;
        // Knöpfe
        boolean inWorld = inGame();
        double bx = ix + iw;
        if (inWorld) {
            double bw = 130;
            bx -= bw;
            button(u, "cb:chat", "Put in chat", "chat", bx, y, bw, true, view);
            bx -= 8;
        }
        boolean copied = System.currentTimeMillis() - s.copiedAt < 1500;
        double cw = 96;
        bx -= cw;
        button(u, "cb:copy", copied ? "Copied" : "Copy", copied ? "check" : "copy", bx, y, cw, false, view);
        if (!s.steps.isEmpty()) {
            String rid = "cb:reset";
            float rp = u.hp(rid);
            u.drawIcon("undo", ix, y + 10, 15, c(rp > 0 ? TEXT_BRIGHT : MUTED), 2f);
            u.text("Start over", ix + 22, y + 10, Fonts.inter(Fonts.SEMIBOLD, 12), c(rp > 0 ? TEXT_BRIGHT : MUTED));
            hitIn(u, rid, ix - 4, y + 2, 100, 32, 8, view);
        }
        y += 36 + 14;
        s.builderH = y - y0;
        return y;
    }

    /** Breite der Beschriftungs-Spalte im Baukasten */
    private static final double LBL = 150;

    private static String pretty(String n) {
        StringBuilder b = new StringBuilder();
        for (char ch : n.toCharArray()) {
            if (Character.isUpperCase(ch)) b.append(' ').append(Character.toLowerCase(ch));
            else b.append(ch == '_' ? ' ' : ch);
        }
        String r = b.toString().trim();
        return r.isEmpty() ? n : Character.toUpperCase(r.charAt(0)) + r.substring(1);
    }

    private static double chips(Ui u, String idPrefix, List<String[]> items, String selected, int col, double x, double y, double right, Rectangle2D view) {
        double cx = x, cy = y;
        for (int k = 0; k < items.size(); k++) {
            String[] q = items.get(k);
            double tw = u.width(q[0], Fonts.inter(Fonts.SEMIBOLD, 12)) + 22;
            if (cx + tw > right && cx > x) {
                cx = x;
                cy += 36;
            }
            chipBtn(u, idPrefix + q[1], q[0], cx, cy, q[1].equals(selected), col, view);
            cx += tw + 6;
        }
        return cy + 36;
    }

    private static String litLabel(String w) {
        return w.equals("*") ? "all (*)" : w;
    }

    /** Erlaubter Bereich einer Zahl {min, max}; bei /enchant die höchste Stufe der gewählten Verzauberung */
    private static double[] bounds(State s, MeepediaIndex idx, String owner, int i) {
        Step st = s.steps.get(i);
        var t = ((ArgumentCommandNode<?, ?>) st.node).getType();
        double min = -Double.MAX_VALUE, max = Double.MAX_VALUE;
        if (t instanceof IntegerArgumentType it) { min = it.getMinimum(); max = it.getMaximum(); }
        else if (t instanceof LongArgumentType lt) { min = lt.getMinimum(); max = lt.getMaximum(); }
        else if (t instanceof FloatArgumentType ft) { min = ft.getMinimum(); max = ft.getMaximum(); }
        else if (t instanceof DoubleArgumentType dt) { min = dt.getMinimum(); max = dt.getMaximum(); }
        if (owner.equals("enchant") && st.node.getName().equals("level")) {
            for (Step o : s.steps) if (o.node.getName().equals("enchantment") && o.tf != null) {
                int ml = CommandIndex.maxLevel(idx, o.tf.text.trim().contains(":") ? o.tf.text.trim() : "minecraft:" + o.tf.text.trim());
                if (ml > 0) max = ml;
            }
        }
        return new double[]{min, max};
    }

    /** Zusätze für Daten in { } – je nachdem, ob es ein Mob oder ein Block ist */
    private static final String[][] NBT_ENTITY = {{"No AI", "NoAI:1b"}, {"Can't be hurt", "Invulnerable:1b"}, {"Silent", "Silent:1b"},
            {"No gravity", "NoGravity:1b"}, {"Glowing", "Glowing:1b"}, {"Never despawns", "PersistenceRequired:1b"}, {"Name", "CustomName:\"Bob\""},
            {"Name always shown", "CustomNameVisible:1b"}, {"Baby", "Age:-24000"}, {"On fire", "Fire:200s"}, {"Tag", "Tags:[\"my_tag\"]"},
            {"Health", "Health:40f"}, {"Max health", "attributes:[{id:\"minecraft:max_health\",base:40}]"},
            {"Gear", "equipment:{mainhand:{id:\"minecraft:diamond_sword\",count:1},head:{id:\"minecraft:diamond_helmet\",count:1}}"},
            {"Effects", "active_effects:[{id:\"minecraft:speed\",amplifier:1,duration:600}]"}, {"Picks up items", "CanPickUpLoot:1b"},
            {"Left-handed", "LeftHanded:1b"}, {"Facing", "Rotation:[90f,0f]"}, {"Launched up", "Motion:[0.0,1.0,0.0]"},
            {"Rider on top", "Passengers:[{id:\"minecraft:zombie\"}]"}};
    /** Extras nur für bestimmte Mobs (stehen vor den allgemeinen) */
    private static final Map<String, String[][]> NBT_BY_ENTITY = new java.util.HashMap<>();
    static {
        NBT_BY_ENTITY.put("armor_stand", new String[][]{{"Arms", "ShowArms:1b"}, {"Small", "Small:1b"}, {"No base plate", "NoBasePlate:1b"},
                {"Invisible", "Invisible:1b"}, {"Marker (no hitbox)", "Marker:1b"}});
        NBT_BY_ENTITY.put("item", new String[][]{{"Which item", "Item:{id:\"minecraft:diamond\",count:1}"}, {"Pickup delay", "PickupDelay:40s"}});
        NBT_BY_ENTITY.put("falling_block", new String[][]{{"Which block", "BlockState:{Name:\"minecraft:sand\"}"}, {"Don't disappear", "Time:1"}});
        NBT_BY_ENTITY.put("creeper", new String[][]{{"Charged", "powered:1b"}, {"Blast size", "ExplosionRadius:6b"}, {"Fuse", "Fuse:15s"}});
        NBT_BY_ENTITY.put("slime", new String[][]{{"Size", "Size:3"}});
        NBT_BY_ENTITY.put("magma_cube", new String[][]{{"Size", "Size:3"}});
        NBT_BY_ENTITY.put("villager", new String[][]{{"Job and level", "VillagerData:{profession:\"minecraft:librarian\",level:5,type:\"minecraft:plains\"}"}});
        NBT_BY_ENTITY.put("zombie", new String[][]{{"Breaks doors", "CanBreakDoors:1b"}, {"Baby zombie", "IsBaby:1b"}});
        NBT_BY_ENTITY.put("husk", new String[][]{{"Breaks doors", "CanBreakDoors:1b"}, {"Baby zombie", "IsBaby:1b"}});
        NBT_BY_ENTITY.put("drowned", new String[][]{{"Baby zombie", "IsBaby:1b"}});
        NBT_BY_ENTITY.put("zombie_villager", new String[][]{{"Baby zombie", "IsBaby:1b"}});
        NBT_BY_ENTITY.put("tnt", new String[][]{{"Fuse", "fuse:80s"}});
        NBT_BY_ENTITY.put("experience_orb", new String[][]{{"XP amount", "Value:100s"}});
        NBT_BY_ENTITY.put("sheep", new String[][]{{"Wool color", "Color:14b"}, {"Sheared", "Sheared:1b"}});
        NBT_BY_ENTITY.put("shulker", new String[][]{{"Color", "Color:5b"}});
        NBT_BY_ENTITY.put("iron_golem", new String[][]{{"Built by a player", "PlayerCreated:1b"}});
        NBT_BY_ENTITY.put("enderman", new String[][]{{"Holds a block", "carriedBlockState:{Name:\"minecraft:grass_block\"}"}});
        for (String h : new String[]{"horse", "donkey", "mule", "llama", "camel", "skeleton_horse", "zombie_horse"})
            NBT_BY_ENTITY.put(h, new String[][]{{"Tamed", "Tame:1b"}});
    }
    private static final String[][] NBT_BLOCK = {{"Name", "CustomName:\"Box\""}, {"Empty it", "Items:[]"},
            {"Loot table", "LootTable:\"minecraft:chests/simple_dungeon\""}, {"Lock", "lock:{items:\"minecraft:tripwire_hook\"}"},
            {"Sign text", "front_text:{messages:[\"Hello\",\"\",\"\",\"\"]}"}, {"Spawner mob", "SpawnData:{entity:{id:\"minecraft:zombie\"}}"},
            {"Spawn delay", "Delay:20s"}, {"Command", "Command:\"say hi\""}, {"Always active", "auto:1b"}};

    private static String[][] nbtPresets(String line) {
        String l = line + " ";
        if (l.startsWith("/summon ") || l.contains(" summon ") || l.contains(" entity ")) {
            // passende Extras für diese Art von Mob dazu (Rüstungsständer, Slime, Creeper …)
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("summon (?:minecraft:)?([a-z0-9_]+)").matcher(l);
            String[][] extra = m.find() ? NBT_BY_ENTITY.get(m.group(1)) : null;
            if (extra == null) return NBT_ENTITY;
            String[][] all = java.util.Arrays.copyOf(extra, extra.length + NBT_ENTITY.length);
            System.arraycopy(NBT_ENTITY, 0, all, extra.length, NBT_ENTITY.length);
            return all;
        }
        if (l.contains(" block ")) return NBT_BLOCK;
        return null;
    }

    /** Hat dieser Block eigene Daten (Truhe, Schild, Spawner …)? */
    private static boolean hasBlockEntity(String v) {
        String id = v.trim();
        int cut = id.indexOf('[');
        if (cut < 0) cut = id.indexOf('{');
        if (cut >= 0) id = id.substring(0, cut);
        Identifier key = Identifier.tryParse(id.contains(":") ? id : "minecraft:" + id);
        if (key == null || !BuiltInRegistries.BLOCK.containsKey(key)) return false;
        return BuiltInRegistries.BLOCK.getValue(key) instanceof net.minecraft.world.level.block.EntityBlock;
    }

    static String toggleNbt(String text, String snip) {
        String key = snip.substring(0, snip.indexOf(':'));
        String t = text.trim();
        if (t.contains(key + ":")) {
            t = t.replaceAll(",?\\s*" + java.util.regex.Pattern.quote(key) + ":(\"[^\"]*\"|\\[[^\\]]*\\]|[^,}]*)", "");
            t = t.replace("{,", "{");
            return t.equals("{}") ? "" : t;
        }
        if (t.isEmpty() || t.equals("{}")) return "{" + snip + "}";
        if (t.endsWith("}")) return t.substring(0, t.length() - 1) + "," + snip + "}";
        return t;
    }

    static final String[][] COLORS = {{"white", "ffffff"}, {"gray", "aaaaaa"}, {"dark_gray", "555555"}, {"black", "000000"}, {"red", "ff5555"},
            {"dark_red", "aa0000"}, {"gold", "ffaa00"}, {"yellow", "ffff55"}, {"green", "55ff55"}, {"dark_green", "00aa00"}, {"aqua", "55ffff"},
            {"dark_aqua", "00aaaa"}, {"blue", "5555ff"}, {"dark_blue", "0000aa"}, {"light_purple", "ff55ff"}, {"dark_purple", "aa00aa"}};

    private static double stepRow(Ui u, State s, MeepediaIndex idx, String name, CommandNode<CommandSourceStack> root, int i, Step stp,
                                  List<CommandNode<CommandSourceStack>> sib, int col, double x, double y, double w, Rectangle2D view) {
        CommandIndex.Info info = infoFor(s, name, i - 1, root, idx);
        String owner = info != null ? info.name : name;
        boolean choice = sib.size() > 1;
        Font lf = Fonts.inter(Fonts.SEMIBOLD, 10.5f);
        String[] ex = stp.tf == null ? new String[]{"Choose", ""} : explain(info, stp.node);
        String label = (choice && stp.tf == null ? "CHOOSE" : ex[0].toUpperCase(Locale.ROOT));
        u.rr(x, y + 9, 7, 7, 3.5, c(col));
        // Beschriftung darf zwei Zeilen haben
        String[] lw = splitLabel(u, label, lf, LBL - 20);
        u.text(lw[0], x + 13, y + 6, lf, c(col));
        if (lw[1] != null) u.text(lw[1], x + 13, y + 20, lf, c(col));
        double cx = x + LBL, right = x + w;
        double cy = y;
        Font df = Fonts.inter(Fonts.REGULAR, 12);
        if (choice) {
            // Auswahl zwischen den Wegen an dieser Stelle; viele feste Wörter (Befehle nach „run“, Spielregeln) → Liste
            boolean allLit = sib.stream().allMatch(n -> n instanceof LiteralCommandNode<?>);
            if (sib.size() > 14 && allLit) {
                String shown = stp.node.getName();
                if (owner.equals("gamerule")) {
                    String gn = CommandIndex.gameRule(shown)[0];
                    if (gn != null) shown = gn + "  (" + shown + ")";
                }
                chipBtn(u, "cb:lit:" + i, shown + "   ·   change…", cx, cy, true, col, view);
                cy += 36;
            } else {
                List<String[]> opts = new ArrayList<>();
                for (int k = 0; k < sib.size(); k++) {
                    var n = sib.get(k);
                    opts.add(new String[]{n instanceof LiteralCommandNode<?> ? litLabel(n.getName()) : explain(info, n)[0].toLowerCase(Locale.ROOT), Integer.toString(k)});
                }
                cy = chips(u, "cb:pick:" + i + ":", opts, Integer.toString(sib.indexOf(stp.node)), stp.tf == null ? col : 0x93c5fd, cx, cy, right, view);
            }
            // Erklärung: zum Wort unter der Maus, sonst zum gewählten
            CommandNode<CommandSourceStack> shownNode = stp.node;
            String hv = u.f.hover;
            String pre = "cb:pick:" + i + ":";
            if (hv != null && hv.startsWith(pre)) {
                int k = Integer.parseInt(hv.substring(pre.length()));
                if (k < sib.size()) shownNode = sib.get(k);
            }
            String d = shownNode instanceof LiteralCommandNode<?> ? litDesc(idx, owner, shownNode) : shownNode != stp.node ? explain(info, shownNode)[1] : null;
            if (d != null && !d.isEmpty()) {
                cy = wrap(u, d, cx, cy - 2, w - LBL, 12, c(shownNode == stp.node ? MUTED : SOFT)) + 2;
            }
            if (stp.tf == null) return cy + 6;
            cy += 2;
        }
        ArgumentCommandNode<?, ?> a = (ArgumentCommandNode<?, ?>) stp.node;
        String type = CommandIndex.typeName(a.getType());
        Minecraft mc = Minecraft.getInstance();
        boolean live = mc != null;
        List<String[]> quick = new ArrayList<>(); // {Text, Wert}
        List<String> opts = List.of();
        boolean browse = false;
        double aw = w - LBL;
        String prefix = line(s, name, i) + " ";
        switch (type) {
            case "EntityArgument", "GameProfileArgument", "ScoreHolderArgument" -> {
                quick.add(new String[]{"Me", "@s"});
                quick.add(new String[]{"Nearest player", "@p"});
                quick.add(new String[]{"Everyone", "@a"});
                if (!type.equals("GameProfileArgument")) {
                    quick.add(new String[]{"Nearest entity", "@n"});
                    quick.add(new String[]{"All entities", "@e"});
                }
                if (live && mc.getConnection() != null) {
                    int n = 0;
                    for (var p : mc.getConnection().getOnlinePlayers()) {
                        String pn = p.getProfile().name();
                        if (n++ >= 3) break;
                        if (mc.player != null && pn.equals(mc.player.getGameProfile().name())) continue;
                        quick.add(new String[]{pn, pn});
                    }
                }
            }
            case "BoolArgumentType" -> {
                quick.add(new String[]{"Yes (true)", "true"});
                quick.add(new String[]{"No (false)", "false"});
            }
            case "BlockPosArgument", "Vec3Argument", "ColumnPosArgument", "Vec2Argument" -> {
                boolean two = type.equals("ColumnPosArgument") || type.equals("Vec2Argument");
                quick.add(new String[]{"Where I stand", two ? "~ ~" : "~ ~ ~"});
                if (live && mc.player != null) {
                    var p = mc.player.blockPosition();
                    quick.add(new String[]{"My exact spot", two ? p.getX() + " " + p.getZ() : p.getX() + " " + p.getY() + " " + p.getZ()});
                    HitResult hr = mc.hitResult;
                    if (hr instanceof BlockHitResult bh && hr.getType() == HitResult.Type.BLOCK) {
                        var b = bh.getBlockPos();
                        quick.add(new String[]{"Block I look at", two ? b.getX() + " " + b.getZ() : b.getX() + " " + b.getY() + " " + b.getZ()});
                    }
                }
                if (!two) {
                    quick.add(new String[]{"1 up", "~ ~1 ~"});
                    quick.add(new String[]{"5 ahead", "^ ^ ^5"});
                }
            }
            case "RotationArgument" -> {
                quick.add(new String[]{"Same as now", "~ ~"});
                quick.add(new String[]{"North", "180 0"});
                quick.add(new String[]{"East", "-90 0"});
                quick.add(new String[]{"South", "0 0"});
                quick.add(new String[]{"West", "90 0"});
            }
            case "TimeArgument" -> {
                quick.add(new String[]{"1 day", "1d"});
                quick.add(new String[]{"1 minute", "60s"});
                quick.add(new String[]{"10 seconds", "10s"});
            }
            case "IntegerArgumentType", "LongArgumentType", "FloatArgumentType", "DoubleArgumentType", "RangeArgument", "ComponentArgument" -> {
            }
            case "CompoundTagArgument" -> {
                String[][] pr = nbtPresets(prefix);
                if (pr != null) {
                    double qx = cx, qy = cy;
                    Font f = Fonts.inter(Fonts.SEMIBOLD, 12);
                    for (int k = 0; k < pr.length; k++) {
                        boolean on = stp.tf.text.contains(pr[k][1].substring(0, pr[k][1].indexOf(':')) + ":");
                        String t = (on ? "✓ " : "+ ") + pr[k][0];
                        double tw = u.width(t, f) + 22;
                        if (qx + tw > right && qx > cx) {
                            qx = cx;
                            qy += 36;
                        }
                        chipBtn(u, "cb:nbt:" + i + ":" + k, t, qx, qy, on, col, view);
                        qx += tw + 6;
                    }
                    cy = qy + 36;
                }
            }
            default -> {
                opts = CommandIndex.options(idx, prefix, a);
                boolean ids = type.contains("Item") || type.contains("Block") || type.startsWith("Resource") || type.equals("IdentifierArgument")
                        || type.equals("ParticleArgument") || type.equals("FunctionArgument") || type.startsWith("Slot");
                if (!opts.isEmpty() && opts.size() <= 8 && !ids) for (String v : opts) quick.add(new String[]{label(v), v});
                else if (!opts.isEmpty()) browse = true;
            }
        }
        boolean number = type.endsWith("ArgumentType") && !type.equals("BoolArgumentType") && !type.equals("StringArgumentType");
        if (!quick.isEmpty()) cy = chips(u, "cb:set:" + i + ":", quick, stp.tf.text.trim(), col, cx, cy, right, view);
        double fw = Math.min(aw, number ? 170 : browse ? aw - 110 : aw);
        double fx = cx;
        String hint = null;
        if (stp.range) {
            // Bereich: kleinste und größte Zahl getrennt, die „..“ kommen von selbst
            List<String[]> rq = List.of(new String[]{"Dice 1–6", "1..6"}, new String[]{"1–10", "1..10"}, new String[]{"1–100", "1..100"}, new String[]{"Coin 0–1", "0..1"});
            String curR = stp.lo.text.trim() + ".." + stp.hi.text.trim();
            cy = chips(u, "cb:rng:" + i + ":", rq, curR, col, cx, cy, right, view);
            fieldIn(u, "f:cbl:" + i, cx, cy, 120, stp.lo, view);
            u.textMid("to", cx + 132, cy + 17, Fonts.inter(Fonts.SEMIBOLD, 12.5f), c(MUTED));
            fieldIn(u, "f:cbh:" + i, cx + 158, cy, 120, stp.hi, view);
            u.text("Leave one empty for “at least” / “at most”", cx + 292, cy + 10, Fonts.inter(Fonts.REGULAR, 11.5f), c(DIM));
            cy += 40;
        } else if (number) {
            double[] bd = bounds(s, idx, owner, i);
            // zu große Zahlen gleich zurücksetzen, zu kleine erst nach dem Tippen
            try {
                String tx = stp.tf.text.trim();
                if (!tx.isEmpty() && !tx.equals("-")) {
                    double v = Double.parseDouble(tx);
                    if (v > bd[1]) stp.tf.setText(fmt(bd[1]));
                    else if (v < bd[0] && !stp.tf.focused) stp.tf.setText(fmt(bd[0]));
                }
            } catch (NumberFormatException ignored) {
            }
            boolean lowOk = bd[0] > -1e9, highOk = bd[1] < 1e9;
            if (lowOk && highOk) hint = "From " + fmt(bd[0]) + " to " + fmt(bd[1]);
            else if (highOk) hint = "Up to " + fmt(bd[1]);
            else if (lowOk) hint = "At least " + fmt(bd[0]);
            iconBtn(u, "cb:dec:" + i, "minus", cx, cy, view);
            fx = cx + 38;
            fieldIn(u, "f:cb:" + i, fx, cy, fw - 76, stp.tf, view);
            iconBtn(u, "cb:inc:" + i, "plus", cx + fw - 34, cy, view);
            s.fieldPos.put(i, new double[]{fx, cy, fw - 76});
            if (hint != null) u.textMid(hint, cx + fw + 12, cy + 17, Fonts.inter(Fonts.MEDIUM, 12), c(DIM));
            cy += 40;
        } else {
            fieldIn(u, "f:cb:" + i, fx, cy, fw, stp.tf, view);
            s.fieldPos.put(i, new double[]{fx, cy, fw});
            if (browse) {
                String v = stp.tf.text.trim();
                Identifier key = Identifier.tryParse(v.contains("[") ? v.substring(0, v.indexOf('[')) : v);
                if (s.popup < 0 && key != null && BuiltInRegistries.ITEM.containsKey(key) && !key.getPath().equals("air") && view.contains(cx + fw - 30, cy + 8))
                    u.f.item(key.toString(), cx + fw - 30, cy + 7, 20, null);
                chipBtn(u, "cb:browse:" + i, "Browse " + opts.size() + "…", cx + fw + 8, cy + 2, false, col, view);
            }
            cy += 40;
        }
        if (stp.comp) cy = textStyle(u, i, stp, cx, cy, aw, view);
        if (!ex[1].isEmpty()) {
            cy = wrap(u, ex[1], cx, cy - 2, aw, 12, c(MUTED)) + 2;
        }
        if (browse && opts.isEmpty()) cy = wrap(u, "Nothing to suggest here yet. Open a world with data packs to see more.", cx, cy, aw, 11.5f, c(DIM));
        // Items: Verzauberungen und Name dazu
        if (type.equals("ItemArgument")) cy = itemExtras(u, s, idx, i, stp, col, cx, cy + 4, aw, view);
        // Blöcke mit Inhalt (Truhe, Schild, Spawner …): Daten in { } direkt hinter dem Block
        if (type.equals("BlockStateArgument") && hasBlockEntity(stp.tf.text)) {
            double qx = cx, qy = cy + 2;
            Font f = Fonts.inter(Fonts.SEMIBOLD, 12);
            u.text("DATA", cx - LBL + 13, qy + 9, Fonts.inter(Fonts.SEMIBOLD, 10.5f), c(col));
            for (int k = 0; k < NBT_BLOCK.length; k++) {
                String key = NBT_BLOCK[k][1].substring(0, NBT_BLOCK[k][1].indexOf(':'));
                String v = stp.tf.text;
                boolean on = v.contains("{") && v.substring(v.indexOf('{')).contains(key + ":");
                String t = (on ? "✓ " : "+ ") + NBT_BLOCK[k][0];
                double tw = u.width(t, f) + 22;
                if (qx + tw > right && qx > cx) {
                    qx = cx;
                    qy += 36;
                }
                chipBtn(u, "cb:bnbt:" + i + ":" + k, t, qx, qy, on, col, view);
                qx += tw + 6;
            }
            cy = qy + 40;
        }
        return cy + 8;
    }

    /** Farbe und Stil für Text in { } – mit Vorschau */
    private static double textStyle(Ui u, int i, Step stp, double x, double y, double w, Rectangle2D view) {
        String raw = stp.tf.text.trim();
        if (raw.startsWith("{") || raw.startsWith("[") || raw.startsWith("\"")) return y;
        // Farbe: ein Knopf, der eine kleine Palette aufklappt; daneben die Stile
        String cname = stp.color == null ? "No color" : pretty(stp.color);
        int crgb = 0xffffff;
        for (String[] col : COLORS) if (col[0].equals(stp.color)) crgb = Integer.parseInt(col[1], 16);
        Font f = Fonts.inter(Fonts.SEMIBOLD, 12);
        String cid = "cb:colopen:" + i;
        float chp = u.hp(cid);
        double cw = u.width(cname, f) + 62;
        u.rr(x, y - 2, cw, 28, 9, c(0xffffff, stp.colorOpen ? 0.1f : 0.05f + 0.04f * chp));
        u.strokeRr(x, y - 2, cw, 28, 9, c(0xffffff, stp.colorOpen ? 0.25f : 0.09f));
        u.rr(x + 9, y + 5, 14, 14, 7, c(crgb));
        u.strokeRr(x + 9, y + 5, 14, 14, 7, c(0xffffff, 0.3f));
        u.textMid(cname, x + 31, y + 12, f, c(TEXT_BRIGHT));
        u.drawIcon(stp.colorOpen ? "chevron-up" : "chevron-down", x + cw - 22, y + 5, 13, c(MUTED), 2f);
        hitIn(u, cid, x, y - 2, cw, 28, 9, view);
        double sx = x + cw + 10;
        String[][] st = {{"bold", "B"}, {"italic", "I"}, {"underlined", "U"}, {"strikethrough", "S"}};
        for (String[] t : st) {
            String id = "cb:sty:" + i + ":" + t[0];
            boolean on = stp.styles.contains(t[0]);
            float hp = u.hp(id);
            u.rr(sx, y - 2, 26, 26, 7, on ? c(0x93c5fd, 0.25f) : c(0xffffff, 0.05f + 0.05f * hp));
            u.strokeRr(sx, y - 2, 26, 26, 7, on ? c(0x93c5fd, 0.7f) : c(0xffffff, 0.1f));
            Font bf = Fonts.inter(t[0].equals("bold") ? Fonts.BOLD : Fonts.MEDIUM, 13);
            if (t[0].equals("italic")) bf = bf.deriveFont(java.awt.geom.AffineTransform.getShearInstance(-0.22, 0));
            u.textMid(t[1], sx + 13 - u.width(t[1], bf) / 2, y + 11, bf, c(on ? TEXT_BRIGHT : SOFT));
            hitIn(u, id, sx, y - 2, 26, 26, 7, view);
            sx += 30;
        }
        y += 32;
        if (stp.colorOpen) {
            // Palette: 2 Reihen à 8 Farben plus „keine“
            double px = x, py = y;
            u.rr(px, py, 8 * 30 + 16, 2 * 30 + 16 + 24, 12, c(0x0b1018, 0.95f));
            u.strokeRr(px, py, 8 * 30 + 16, 2 * 30 + 16 + 24, 12, c(0xffffff, 0.1f));
            for (int k = 0; k < COLORS.length; k++) {
                String[] col = COLORS[k];
                double dx = px + 10 + (k % 8) * 30, dy = py + 10 + (k / 8) * 30;
                String id = "cb:col:" + i + ":" + col[0];
                float hp = u.hp(id);
                if (col[0].equals(stp.color)) u.strokeRr(dx - 2, dy - 2, 28, 28, 14, c(0xffffff, 0.9f));
                u.rr(dx + 1, dy + 1, 22, 22, 11, c(Integer.parseInt(col[1], 16)));
                u.strokeRr(dx + 1, dy + 1, 22, 22, 11, c(0xffffff, 0.2f + 0.4f * hp));
                hitIn(u, id, dx - 1, dy - 1, 26, 26, 13, view);
            }
            String nid = "cb:col:" + i + ":none";
            float np = u.hp(nid);
            u.text("No color", px + 12, py + 2 * 30 + 14, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(np > 0 || stp.color == null ? TEXT_BRIGHT : MUTED));
            hitIn(u, nid, px + 6, py + 2 * 30 + 8, 80, 22, 6, view);
            String hvc = u.f.hover;
            String pre = "cb:col:" + i + ":";
            if (hvc != null && hvc.startsWith(pre) && !hvc.endsWith(":none"))
                u.textRight(pretty(hvc.substring(pre.length())), px + 8 * 30 + 6, py + 2 * 30 + 14, Fonts.inter(Fonts.MEDIUM, 11.5f), c(SOFT));
            y += 2 * 30 + 16 + 24 + 10;
        }
        String hv = u.f.hover;
        String hoverCol = null;
        if (hv != null && hv.startsWith("cb:col:" + i + ":") && !hv.endsWith(":none")) hoverCol = hv.substring(("cb:col:" + i + ":").length());
        if (!raw.isEmpty()) {
            int rgb = 0xffffff;
            String cn = hoverCol != null ? hoverCol : stp.color;
            for (String[] col : COLORS) if (col[0].equals(cn)) rgb = Integer.parseInt(col[1], 16);
            Font pf = Fonts.inter(stp.styles.contains("bold") ? Fonts.BOLD : Fonts.MEDIUM, 14);
            if (stp.styles.contains("italic")) pf = pf.deriveFont(java.awt.geom.AffineTransform.getShearInstance(-0.22, 0));
            u.text("Preview", x, y + 3, Fonts.inter(Fonts.SEMIBOLD, 11), c(DIM));
            u.rr(x + 56, y - 4, w - 56, 28, 8, c(0x000000, 0.45f));
            String pt = u.fit(raw, pf, w - 80);
            u.text(pt, x + 66, y + 1, pf, c(rgb));
            double pw = u.width(pt, pf);
            if (stp.styles.contains("underlined")) u.rr(x + 66, y + 18, pw, 1.5, 0, c(rgb));
            if (stp.styles.contains("strikethrough")) u.rr(x + 66, y + 9, pw, 1.5, 0, c(rgb));
            y += 32;
        }
        return y;
    }

    private static String[] splitLabel(Ui u, String t, Font f, double w) {
        if (u.width(t, f) <= w || !t.contains(" ")) return new String[]{u.fit(t, f, w), null};
        String[] words = t.split(" ");
        String a = "";
        int k = 0;
        for (; k < words.length; k++) {
            String n = a.isEmpty() ? words[k] : a + " " + words[k];
            if (u.width(n, f) > w && !a.isEmpty()) break;
            a = n;
        }
        String b = String.join(" ", java.util.Arrays.copyOfRange(words, k, words.length));
        return new String[]{a, b.isEmpty() ? null : u.fit(b, f, w)};
    }

    private static double itemExtras(Ui u, State s, MeepediaIndex idx, int i, Step stp, int col, double x, double y, double w, Rectangle2D view) {
        u.text("EXTRAS", x - LBL + 13, y + 9, Fonts.inter(Fonts.SEMIBOLD, 10.5f), c(0xc4b5fd));
        double cx = x, cy = y;
        Font f = Fonts.inter(Fonts.SEMIBOLD, 12);
        for (int k = 0; k < stp.ench.size(); k++) {
            String[] e = stp.ench.get(k);
            TextField ctf = stp.enchTf.get(e[0]);
            // eigene Stufe: Name + kleines Zahlenfeld; sonst Name + Stufe (Klick = eine Stufe höher) + Stift
            String t = ctf != null ? label(e[0]) : label(e[0]) + " " + roman(Integer.parseInt(e[1]));
            double fieldW = 58;
            double tw = u.width(t, f) + 44 + (ctf != null ? fieldW + 6 : 24);
            if (cx + tw > x + w && cx > x) {
                cx = x;
                cy += 36;
            }
            String id = "cb:enchlvl:" + i + ":" + k;
            float hp = ctf != null ? 0f : u.hp(id);
            u.rr(cx, cy, tw, 30, 9, c(0xc4b5fd, 0.14f + 0.06f * hp));
            u.strokeRr(cx, cy, tw, 30, 9, c(0xc4b5fd, 0.5f));
            u.textMid(t, cx + 11, cy + 15, f, c(TEXT_BRIGHT));
            double after = cx + 11 + u.width(t, f) + 6;
            if (ctf != null) {
                if (cy + 30 >= view.getY() && cy <= view.getMaxY()) u.textField("f:cbe:" + i + ":" + k, after, cy + 3, fieldW, 24, ctf, Fonts.mono(false, 12.5f), null, 0, 8);
            } else {
                hitIn(u, id, cx, cy, after - cx, 30, 9, view);
                String pid = "cb:enchedit:" + i + ":" + k;
                float pp = u.hp(pid);
                u.drawIcon("pencil", after + 2, cy + 8, 13, c(pp > 0 ? TEXT_BRIGHT : 0xa78bfa), 2f);
                hitIn(u, pid, after - 2, cy, 22, 30, 9, view);
            }
            String xid = "cb:enchdel:" + i + ":" + k;
            float xp = u.hp(xid);
            u.drawIcon("close", cx + tw - 24, cy + 8, 13, c(xp > 0 ? TEXT_BRIGHT : 0xa78bfa), 2f);
            hitIn(u, xid, cx + tw - 28, cy, 28, 30, 9, view);
            cx += tw + 6;
        }
        double tw = u.width("+ Enchantment", f) + 22;
        if (cx + tw > x + w && cx > x) {
            cx = x;
            cy += 36;
        }
        chipBtn(u, "cb:ench:" + i, "+ Enchantment", cx, cy, false, 0xc4b5fd, view);
        cx += tw + 6;
        if (!stp.nameOn) {
            chipBtn(u, "cb:name:" + i, "+ Name", cx, cy, false, 0xc4b5fd, view);
            cx += u.width("+ Name", f) + 22 + 6;
        }
        chipBtn(u, "cb:comp:" + i, "+ More…", cx, cy, false, 0xc4b5fd, view);
        cy += 36;
        if (stp.nameOn) {
            fieldIn(u, "f:cbn:" + i, x, cy, Math.min(w, 320), stp.nameTf, view);
            cy += 40;
        }
        // weitere Item-Daten: jede als Chip (× entfernt), darunter die Werte zum Ändern
        List<String> comps = ItemData.split(stp.compTf.text);
        if (!comps.isEmpty()) {
            double qx = x;
            for (String cpart : comps) {
                String key = ItemData.key(cpart);
                String t = ItemData.label(key);
                double tw2 = u.width(t, f) + 44;
                if (qx + tw2 > x + w && qx > x) {
                    qx = x;
                    cy += 36;
                }
                u.rr(qx, cy, tw2, 30, 9, c(0xc4b5fd, 0.14f));
                u.strokeRr(qx, cy, tw2, 30, 9, c(0xc4b5fd, 0.5f));
                u.textMid(t, qx + 11, cy + 15, f, c(TEXT_BRIGHT));
                String xid = "cb:compdel:" + i + ":" + key;
                float xp = u.hp(xid);
                u.drawIcon("close", qx + tw2 - 24, cy + 8, 13, c(xp > 0 ? TEXT_BRIGHT : 0xa78bfa), 2f);
                hitIn(u, xid, qx + tw2 - 28, cy, 28, 30, 9, view);
                qx += tw2 + 6;
            }
            cy += 36;
            fieldIn(u, "f:cbc:" + i, x, cy, w, stp.compTf, view);
            cy += 40;
            String itemId = stp.tf.text.trim();
            for (String cpart : comps) {
                String hint = ItemData.hint(ItemData.key(cpart), itemId);
                if (hint != null) cy = wrap(u, hint, x, cy - 2, w, 11.5f, c(DIM)) + 2;
            }
            cy += 4;
        }
        if (!stp.ench.isEmpty()) {
            u.text("Click an enchantment to raise its level \u00b7 pencil: any level from 1 to 255", x, cy, Fonts.inter(Fonts.REGULAR, 11.5f), c(DIM));
            cy += 18;
        }
        return cy;
    }

    private static String roman(int n) {
        String[] r = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
        return n >= 0 && n < r.length ? r[n] : Integer.toString(n);
    }

    private static void fieldIn(Ui u, String id, double x, double y, double w, TextField tf, Rectangle2D view) {
        if (y + 34 < view.getY() || y > view.getMaxY()) return;
        u.textField(id, x, y, w, 34, tf, Fonts.mono(false, 13), null, 0, 12);
    }

    private static void chipBtn(Ui u, String id, String t, double x, double y, boolean on, int col, Rectangle2D view) {
        Font f = Fonts.inter(Fonts.SEMIBOLD, 12);
        double w = u.width(t, f) + 22;
        float hp = u.hp(id);
        u.rr(x, y, w, 30, 9, on ? c(col, 0.18f + 0.06f * hp) : c(0xffffff, 0.05f + 0.04f * hp));
        u.strokeRr(x, y, w, 30, 9, on ? c(col, 0.6f) : c(0xffffff, 0.09f));
        u.textMid(t, x + 11, y + 15, f, c(on || hp > 0 ? TEXT_BRIGHT : SOFT));
        hitIn(u, id, x, y, w, 30, 9, view);
    }

    private static void iconBtn(Ui u, String id, String icon, double x, double y, Rectangle2D view) {
        float hp = u.hp(id);
        u.rr(x, y, 34, 34, 10, c(0xffffff, 0.05f + 0.05f * hp));
        u.drawIcon(icon, x + 10, y + 10, 14, c(hp > 0 ? TEXT_BRIGHT : MUTED), 2f);
        hitIn(u, id, x, y, 34, 34, 10, view);
    }

    private static void button(Ui u, String id, String t, String icon, double x, double y, double w, boolean primary, Rectangle2D view) {
        float hp = u.hp(id);
        Theme.Accent a = Theme.accent();
        if (primary) u.rr(x, y, w, 36, 10, Ui.lg(x, y, x + w, y + 36, lighten(a.c1()), lighten(a.c2())));
        else {
            u.rr(x, y, w, 36, 10, c(0xffffff, 0.06f + 0.05f * hp));
            u.strokeRr(x, y, w, 36, 10, c(0xffffff, 0.12f));
        }
        Font f = Fonts.inter(Fonts.BOLD, 12.5f);
        double tw = u.width(t, f) + 22;
        double tx = x + (w - tw) / 2;
        int fg = primary ? 0x0b1220 : TEXT_BRIGHT;
        u.drawIcon(icon, tx, y + 11, 15, c(fg), 2f);
        u.textMid(t, tx + 22, y + 18, f, c(fg));
        hitIn(u, id, x, y, w, 36, 10, view);
    }

    // ------------------------------------------------------------------ Vorschläge beim Tippen

    /** Werte, die zum Getippten passen (für das Feld mit dem Cursor) */
    private static List<String> matches(State s, MeepediaIndex idx, String name, int i) {
        Step st = s.steps.get(i);
        if (!(st.node instanceof ArgumentCommandNode<?, ?> a)) return List.of();
        List<String> all = CommandIndex.options(idx, line(s, name, i) + " ", a);
        String q = st.tf.text.trim().toLowerCase(Locale.ROOT);
        if (q.contains("[") || q.contains("{")) return List.of();
        List<String> start = new ArrayList<>(), contain = new ArrayList<>();
        for (String v : all) {
            String lv = v.toLowerCase(Locale.ROOT), path = lv.substring(lv.indexOf(':') + 1), lab = label(v).toLowerCase(Locale.ROOT);
            if (lv.equals(q)) return List.of();
            if (q.isEmpty() || lv.startsWith(q) || path.startsWith(q) || lab.startsWith(q)) start.add(v);
            else if (lv.contains(q) || lab.contains(q)) contain.add(v);
        }
        start.addAll(contain);
        return start.size() > 7 ? start.subList(0, 7) : start;
    }

    private static void autocomplete(Ui u, State s, MeepediaIndex idx, String name) {
        s.acStep = -1;
        for (int i = 0; i < s.steps.size(); i++) {
            Step st = s.steps.get(i);
            if (st.tf == null || !st.tf.focused || !s.fieldPos.containsKey(i)) continue;
            List<String> m = matches(s, idx, name, i);
            if (m.isEmpty()) return;
            s.acStep = i;
            s.acItems = m;
            s.acSel = Math.max(0, Math.min(s.acSel, m.size() - 1));
            double[] p = s.fieldPos.get(i);
            double x = p[0], y = p[1] + 38, w = Math.max(p[2], 300), rh = 32, h = m.size() * rh + 30;
            if (y + h > u.f.vh - 10) y = p[1] - 4 - h;
            u.shadow(x, y + 6, w, h, 12, 0.5f, 0x000000);
            u.rr(x, y, w, h, 12, c(0x121822, 0.98f));
            u.strokeRr(x, y, w, h, 12, c(0xffffff, 0.12f));
            for (int k = 0; k < m.size(); k++) {
                String v = m.get(k);
                double ry = y + 4 + k * rh;
                String id = "cb:ac:" + k;
                float hp = u.hp(id);
                if (k == s.acSel || hp > 0) u.rr(x + 4, ry, w - 8, rh - 2, 8, c(Theme.accent().c1(), k == s.acSel ? 0.16f : 0.08f * hp));
                double tx = x + 14;
                Identifier key = v.startsWith("#") ? null : Identifier.tryParse(v);
                if (key != null && BuiltInRegistries.ITEM.containsKey(key)) {
                    u.f.item(key.toString(), x + 12, ry + 5, 20, null);
                    tx = x + 40;
                }
                u.text(u.fit(label(v), Fonts.inter(Fonts.SEMIBOLD, 12.5f), w * 0.5), tx, ry + 7, Fonts.inter(Fonts.SEMIBOLD, 12.5f), c(TEXT_BRIGHT));
                u.textRight(u.fit(v, Fonts.mono(false, 11), w * 0.4), x + w - 14, ry + 9, Fonts.mono(false, 11), c(MUTED));
                u.hit(id, x + 4, ry, w - 8, rh - 2, 8);
            }
            u.text("Tab or Enter picks · ↑ ↓ choose", x + 14, y + h - 22, Fonts.inter(Fonts.MEDIUM, 11), c(DIM));
            return;
        }
    }

    // ------------------------------------------------------------------ Auswahlliste („Browse…“, Befehle, Verzauberungen)

    private static void popup(Ui u, State s, MeepediaIndex idx, String name, CommandNode<CommandSourceStack> root) {
        // Liste nur neu bauen, wenn sich etwas geändert hat (sonst ruckelt das Scrollen)
        String allKey = s.popMode + "|" + s.popStep + "|" + line(s, name, Math.min(s.popStep, s.steps.size())) + "|" + s.steps.size();
        boolean cmdList = false, ruleList = false;
        CommandNode<CommandSourceStack> parent = null;
        if (s.popMode.equals("lit")) {
            parent = s.popStep == 0 ? root : s.steps.get(Math.min(s.popStep, s.steps.size()) - 1).node;
            if (s.popStep >= s.steps.size()) parent = s.steps.isEmpty() ? root : s.steps.get(s.steps.size() - 1).node;
            var d = CommandIndex.local(idx);
            CommandNode<CommandSourceStack> eff = parent.getRedirect() != null ? parent.getRedirect() : parent;
            cmdList = d != null && eff == d.getRoot();
            ruleList = !cmdList && ownerOf(s, name, s.popStep - 1, root, idx).equals("gamerule");
        }
        String title;
        if (!allKey.equals(s.popAllKey)) {
            List<String[]> all = new ArrayList<>(); // {Wert, Name, Zusatz}
            if (s.popMode.equals("lit")) {
                String owner = ownerOf(s, name, s.popStep - 1, root, idx);
                java.util.Set<String> names = new java.util.HashSet<>();
                for (var n : kids(parent)) names.add(n.getName());
                for (var n : kids(parent)) {
                    if (!(n instanceof LiteralCommandNode<?>)) continue;
                    String nm = n.getName();
                    // „minecraft:pvp“ neben „pvp“ ist doppelt
                    if (nm.contains(":") && names.contains(nm.substring(nm.indexOf(':') + 1))) continue;
                    String d = litDesc(idx, owner, n);
                    String shown = cmdList ? "/" + nm : nm;
                    if (ruleList) {
                        String gn = CommandIndex.gameRule(nm)[0];
                        shown = gn != null ? gn : pretty(nm);
                    }
                    all.add(new String[]{nm, shown, d == null ? "" : d});
                }
            } else if (s.popMode.equals("ench")) {
                for (String v : CommandIndex.enchantments(idx)) all.add(new String[]{v, label(v), v});
            } else if (s.popMode.equals("comp")) {
                String item = s.popStep < s.steps.size() && s.steps.get(s.popStep).tf != null ? s.steps.get(s.popStep).tf.text.trim() : "";
                java.util.Set<String> have = new java.util.HashSet<>();
                if (s.popStep < s.steps.size()) for (String cpart : ItemData.split(s.steps.get(s.popStep).compTf.text)) have.add(ItemData.key(cpart));
                for (String[] d : ItemData.options(item)) if (!have.contains(d[0])) all.add(new String[]{d[0], d[1], d[2]});
            } else {
                Step stp = s.steps.get(s.popStep);
                for (String v : CommandIndex.options(idx, line(s, name, s.popStep) + " ", (ArgumentCommandNode<?, ?>) stp.node)) all.add(new String[]{v, label(v), v});
            }
            s.popAll = all;
            s.popAllKey = allKey;
            s.popQ = null;
        }
        if (s.popMode.equals("lit")) title = cmdList ? "Choose a command" : ruleList ? "Choose a game rule" : "Choose one";
        else if (s.popMode.equals("ench")) title = "Add an enchantment";
        else if (s.popMode.equals("comp")) title = "Add item data";
        else title = "Choose " + explain(infoFor(s, name, s.popStep - 1, root, idx), s.steps.get(s.popStep).node)[0].toLowerCase(Locale.ROOT);
        String q = s.popSearch.text.trim().toLowerCase(Locale.ROOT);
        if (!q.equals(s.popQ)) {
            List<String[]> items = new ArrayList<>();
            for (String[] v : s.popAll)
                if (q.isEmpty() || v[0].toLowerCase(Locale.ROOT).contains(q) || v[1].toLowerCase(Locale.ROOT).contains(q) || v[2].toLowerCase(Locale.ROOT).contains(q)) items.add(v);
            s.popFiltered = items;
            s.popQ = q;
        }
        List<String[]> items = s.popFiltered;
        s.popItems = items;
        double w = 480, h = 480, x = u.f.vw / 2 - w / 2, y = u.f.vh / 2 - h / 2;
        u.hit("cb:pop:backdrop", 0, 0, u.f.vw, u.f.vh, 0);
        u.g.setPaint(c(0x000000, 0.35f));
        u.g.fill(new Rectangle2D.Double(0, 0, u.f.vw, u.f.vh));
        u.shadow(x, y + 8, w, h, 16, 0.6f, 0x000000);
        u.rr(x, y, w, h, 16, c(0x111722, 0.99f));
        u.strokeRr(x, y, w, h, 16, c(0xffffff, 0.12f));
        u.hit("cb:pop:panel", x, y, w, h, 16);
        u.text(title, x + 18, y + 16, Fonts.inter(Fonts.SEMIBOLD, 14), c(TEXT_BRIGHT));
        u.textRight(items.size() + " found", x + w - 18, y + 17, Fonts.inter(Fonts.MEDIUM, 12), c(MUTED));
        u.textField("f:cbpop", x + 14, y + 44, w - 28, 38, s.popSearch, Fonts.inter(Fonts.MEDIUM, 13), null, 0, 36);
        u.drawIcon("search", x + 26, y + 55, 16, c(MUTED), 2f);
        boolean two = s.popMode.equals("lit") || s.popMode.equals("comp");
        double ly = y + 92, lh = h - 92 - 10, rh = two ? 46 : 36;
        s.popBox = new double[]{x, ly, w, lh};
        double max = Math.max(0, items.size() * rh - lh);
        // Leiste rechts gezogen? Dann direkt dorthin
        double dragged = u.scrollFor("cbpop", Double.NaN);
        if (!Double.isNaN(dragged)) {
            s.popTarget = dragged;
            s.popScroll = dragged;
        }
        // weich zum Ziel gleiten
        s.popTarget = Math.max(0, Math.min(max, s.popTarget));
        long now = System.nanoTime();
        double dt = s.popT == 0 || now - s.popT > 100_000_000L ? 0.016 : (now - s.popT) / 1e9;
        s.popT = now;
        double diff = s.popTarget - s.popScroll;
        if (Math.abs(diff) < 0.5) s.popScroll = s.popTarget;
        else s.popScroll += diff * (1 - Math.exp(-dt * 16));
        s.popScroll = Math.max(0, Math.min(max, s.popScroll));
        Shape keep = u.g.getClip();
        Rectangle2D view = new Rectangle2D.Double(x, ly, w, lh);
        u.g.clip(view);
        int first = (int) (s.popScroll / rh);
        String cur = s.popMode.equals("value") && s.popStep < s.steps.size() && s.steps.get(s.popStep).tf != null ? s.steps.get(s.popStep).tf.text.trim() : "";
        for (int i = first; i < Math.min(items.size(), first + (int) (lh / rh) + 2); i++) {
            double ry = ly + i * rh - snap(u, s.popScroll);
            String[] v = items.get(i);
            String id = "cb:choose:" + i;
            float hp = u.hp(id);
            boolean on = v[0].equals(cur);
            if (on || hp > 0) u.rr(x + 8, ry, w - 16, rh - 2, 9, on ? c(Theme.accent().c1(), 0.18f) : c(0xffffff, 0.06f * hp));
            Identifier key = v[0].startsWith("#") || two ? null : Identifier.tryParse(v[0]);
            double tx = x + 20;
            if (key != null && BuiltInRegistries.ITEM.containsKey(key) && !key.getPath().equals("air")) {
                u.f.item(key.toString(), x + 18, ry + 7, 22, view);
                tx = x + 50;
            }
            if (two) {
                if (cmdList) u.text(v[1], tx, ry + 5, Fonts.mono(true, 13), c(LINK));
                else {
                    u.text(u.fit(v[1], Fonts.inter(Fonts.SEMIBOLD, 13), w - 230), tx, ry + 5, Fonts.inter(Fonts.SEMIBOLD, 13), c(TEXT_BRIGHT));
                    if (!v[1].equals(v[0])) u.textRight(u.fit(v[0], Fonts.mono(false, 11), 170), x + w - 22, ry + 7, Fonts.mono(false, 11), c(MUTED));
                }
                u.text(u.fit(v[2], Fonts.inter(Fonts.REGULAR, 11.5f), w - 50), tx, ry + 25, Fonts.inter(Fonts.REGULAR, 11.5f), c(MUTED));
            } else {
                u.text(u.fit(v[1], Fonts.inter(Fonts.SEMIBOLD, 13), w - (tx - x) - 190), tx, ry + 9, Fonts.inter(Fonts.SEMIBOLD, 13), c(TEXT_BRIGHT));
                u.textRight(u.fit(v[2], Fonts.mono(false, 11), 180), x + w - 20, ry + 11, Fonts.mono(false, 11), c(MUTED));
            }
            hitIn(u, id, x + 8, ry, w - 16, rh - 2, 9, view);
        }
        u.g.setClip(keep);
        if (items.isEmpty()) u.textMid(s.popAll.isEmpty() ? "Nothing here yet. Open a world with data packs to see more." : "Nothing matches", x + w / 2
                - u.width(s.popAll.isEmpty() ? "Nothing here yet. Open a world with data packs to see more." : "Nothing matches", Fonts.inter(Fonts.MEDIUM, 12.5f)) / 2, ly + 40, Fonts.inter(Fonts.MEDIUM, 12.5f), c(MUTED));
        if (max > 0) u.scrollbar("cbpop", x + w - 9, ly + 2, lh - 4, items.size() * rh, s.popScroll, max, 4, false);
    }

    private static final Map<String, String> LABELS = new java.util.HashMap<>();

    /** lesbarer Name zu einer ID (minecraft:diamond_sword → Diamond Sword, Fortschritte mit ihrem Titel) */
    private static String label(String v) {
        String r = LABELS.get(v);
        if (r != null) return r;
        String p = v.startsWith("#") ? v.substring(1) : v;
        p = p.substring(p.indexOf(':') + 1);
        Identifier key = v.startsWith("#") ? null : Identifier.tryParse(v);
        if (key != null && BuiltInRegistries.ITEM.containsKey(key) && !key.getPath().equals("air"))
            r = de.lordmeep.meepedia.data.Names.item(BuiltInRegistries.ITEM.getValue(key));
        else {
            String adv = v.startsWith("#") ? null : CommandIndex.advancementTitle(v);
            if (adv != null) r = adv;
            else {
                r = pretty(p.replace('/', ' ').replace('.', ' '));
                if (v.startsWith("#")) r = "Any " + r.toLowerCase(Locale.ROOT);
            }
        }
        if (LABELS.size() > 20000) LABELS.clear();
        LABELS.put(v, r);
        return r;
    }

    // ------------------------------------------------------------------ Schreibweise, Teile, Beispiele

    private static final Map<String, String> GENERIC = new java.util.HashMap<>();

    static {
        GENERIC.put("EntityArgument", "Who|A player name, or @s you, @p nearest, @a everyone, @e all entities");
        GENERIC.put("GameProfileArgument", "Which player|A player name");
        GENERIC.put("ScoreHolderArgument", "Who|A name or selector, or * for everyone with a score");
        GENERIC.put("BlockPosArgument", "Where|Block coordinates X Y Z. ~ means where you are");
        GENERIC.put("Vec3Argument", "Where|Coordinates X Y Z. ~ is relative to you, ^ to where you look");
        GENERIC.put("ColumnPosArgument", "Where|X and Z coordinates");
        GENERIC.put("Vec2Argument", "Where|X and Z coordinates");
        GENERIC.put("RotationArgument", "Facing|Turn left/right and up/down, in degrees");
        GENERIC.put("ItemArgument", "Item|An item ID like diamond. Extras go in [ ]");
        GENERIC.put("ItemPredicateArgument", "Item|An item ID, or #tag for a group");
        GENERIC.put("BlockStateArgument", "Block|A block ID like stone. States go in [ ]");
        GENERIC.put("BlockPredicateArgument", "Block|A block ID, or #tag for a group");
        GENERIC.put("IntegerArgumentType", "Number|A whole number");
        GENERIC.put("LongArgumentType", "Number|A whole number");
        GENERIC.put("FloatArgumentType", "Number|A number");
        GENERIC.put("DoubleArgumentType", "Number|A number");
        GENERIC.put("BoolArgumentType", "Yes or no|true or false");
        GENERIC.put("StringArgumentType", "Text|A word or text");
        GENERIC.put("MessageArgument", "Message|Your text");
        GENERIC.put("ComponentArgument", "Text|Type your text, then pick a color and style if you like");
        GENERIC.put("TimeArgument", "Time|Ticks, or with a unit: 1d, 30s, 100t");
        GENERIC.put("GameModeArgument", "Game mode|survival, creative, adventure or spectator");
        GENERIC.put("ColorArgument", "Color|red, blue, gold …");
        GENERIC.put("DimensionArgument", "Dimension|overworld, the_nether or the_end");
        GENERIC.put("ObjectiveArgument", "Objective|Name of a scoreboard objective");
        GENERIC.put("TeamArgument", "Team|A team name");
        GENERIC.put("CompoundTagArgument", "Data|Extra data in { }");
        GENERIC.put("NbtTagArgument", "Data|A data value");
        GENERIC.put("NbtPathArgument", "Data path|Where in the data, like Inventory[0]");
        GENERIC.put("UuidArgument", "UUID|An entity's UUID");
        GENERIC.put("ResourceArgument", "ID|A name from the game, like minecraft:…");
        GENERIC.put("ResourceKeyArgument", "ID|A name from the game, like minecraft:…");
        GENERIC.put("ResourceOrTagArgument", "ID|A name, or #tag for a group");
        GENERIC.put("ResourceOrTagKeyArgument", "ID|A name, or #tag for a group");
        GENERIC.put("IdentifierArgument", "ID|A name like minecraft:…");
        GENERIC.put("ParticleArgument", "Particle|Like minecraft:heart");
        GENERIC.put("RangeArgument", "Range|The lowest and highest number");
        GENERIC.put("FunctionArgument", "Function|A function from a data pack, like mypack:start");
        GENERIC.put("SlotArgument", "Slot|Which slot, like weapon.mainhand or hotbar.0");
        GENERIC.put("SlotsArgument", "Slots|Which slots, like weapon.mainhand or hotbar.*");
    }

    private static double written(Ui u, MeepediaIndex idx, String name, CommandIndex.Info info, double x, double y, double w) {
        u.text("How it's written", x + 4, y, Fonts.inter(Fonts.BOLD, 15), c(TEXT_BRIGHT));
        u.text("< > = needed · [ ] = can be left out", x + 4 + u.width("How it's written", Fonts.inter(Fonts.BOLD, 15)) + 14, y + 3, Fonts.inter(Fonts.REGULAR, 11.5f), c(DIM));
        y += 28;
        List<String> forms = CommandIndex.forms(idx, name);
        Font mf = Fonts.mono(true, 13);
        int shown = 0;
        for (String f : forms) {
            if (shown++ >= 12) {
                u.text("… and " + (forms.size() - 12) + " more forms", x + 4, y, Fonts.inter(Fonts.MEDIUM, 12), c(MUTED));
                y += 22;
                break;
            }
            String t = "/" + name + (f.isEmpty() ? "" : " " + f);
            u.text(u.fit(t, mf, w - 8), x + 4, y, mf, c(SOFT));
            y += 22;
        }
        if (forms.isEmpty()) {
            u.text("/" + name, x + 4, y, mf, c(SOFT));
            y += 22;
        }
        // die Teile
        var args = CommandIndex.arguments(idx, name);
        if (!args.isEmpty()) {
            y += 8;
            int ci = 0;
            for (var e : args.entrySet()) {
                String an = e.getKey();
                String title, desc;
                if (info != null && info.args.containsKey(an)) {
                    title = info.args.get(an).title();
                    desc = info.args.get(an).desc();
                } else {
                    String[] g = GENERIC.getOrDefault(e.getValue(), pretty(an) + "|").split("\\|", 2);
                    title = pretty(an).equalsIgnoreCase(g[0]) ? g[0] : pretty(an);
                    desc = g.length > 1 ? g[1] : "";
                }
                u.rr(x, y, w, 1, 0, c(0xffffff, 0.06f));
                int col = PART[ci++ % PART.length];
                u.text(u.fit("<" + an + ">", Fonts.mono(true, 12.5f), 150), x + 4, y + 10, Fonts.mono(true, 12.5f), c(col));
                u.text(title, x + 170, y + 9, Fonts.inter(Fonts.SEMIBOLD, 13), c(TEXT_BRIGHT));
                double ny = desc.isEmpty() ? y + 30 : wrap(u, desc, x + 170, y + 28, w - 176, 12, c(MUTED));
                y = Math.max(y + 36, ny + 6);
                if (ci >= 14) break;
            }
        }
        return y;
    }

    private static double examples(Ui u, MeepediaIndex idx, CommandIndex.Info info, double x, double y, double w, Rectangle2D view) {
        List<String[]> ok = new ArrayList<>();
        for (String[] e : info.examples) if (CommandIndex.check(idx, e[0]) == null || CommandIndex.local(idx) == null) ok.add(e); // nur, was in dieser Version passt
        if (ok.isEmpty()) return y;
        u.text("Examples", x + 4, y, Fonts.inter(Fonts.BOLD, 15), c(TEXT_BRIGHT));
        y += 28;
        boolean inWorld = inGame();
        for (String[] e : ok) {
            u.rr(x, y, w, 52, 10, c(0xffffff, 0.03f));
            u.strokeRr(x, y, w, 52, 10, c(0xffffff, 0.06f));
            u.text(u.fit(e[0], Fonts.mono(true, 12.5f), w - 110), x + 12, y + 9, Fonts.mono(true, 12.5f), c(LINK));
            u.text(u.fit(e[1], Fonts.inter(Fonts.REGULAR, 12), w - 110), x + 12, y + 29, Fonts.inter(Fonts.REGULAR, 12), c(MUTED));
            String cid = "cmd:copy:" + e[0];
            float cp = u.hp(cid);
            u.drawIcon("copy", x + w - (inWorld ? 66 : 34), y + 18, 16, c(cp > 0 ? TEXT_BRIGHT : DIM), 2f);
            hitIn(u, cid, x + w - (inWorld ? 76 : 44), y + 8, 36, 36, 8, view);
            if (inWorld) {
                String hid = "cmd:chat:" + e[0];
                float hp = u.hp(hid);
                u.drawIcon("chat", x + w - 34, y + 18, 16, c(hp > 0 ? TEXT_BRIGHT : DIM), 2f);
                hitIn(u, hid, x + w - 44, y + 8, 36, 36, 8, view);
            }
            y += 58;
        }
        return y;
    }

    private static void side(Ui u, Cmd cmd, Boolean ok, double x, double y, double w) {
        var info = cmd == null ? null : cmd.info();
        // Kann ich das?
        List<String> lines = new ArrayList<>();
        if (info != null) {
            lines.add(info.op == 0 ? "Everyone can use it, even without commands on." : "Singleplayer: only with commands (cheats) on.");
            if (info.op > 0) lines.add("Servers: needs operator level " + info.op + ".");
        } else if (cmd != null && cmd.origin().equals("server")) lines.add("The server decides who may use it.");
        double h = 46 + (ok != null ? 26 : 0);
        for (String l : lines) h += wrapH(u, l, w - 32) + 2;
        card(u, x, y, w, h);
        u.text("CAN I USE IT?", x + 16, y + 15, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
        double ly = y + 38;
        if (ok != null) {
            u.drawIcon(ok ? "check" : "lock", x + 16, ly, 15, c(ok ? 0x4ade80 : 0xfcd34d), 2f);
            u.text(ok ? "Yes, here." : "Not here.", x + 38, ly, Fonts.inter(Fonts.BOLD, 12.5f), c(TEXT_BRIGHT));
            ly += 26;
        }
        for (String l : lines) ly = wrap(u, l, x + 16, ly, w - 32, 12.5f, c(MUTED)) + 2;
        y += h + 12;
        if (info != null && !info.notes.isEmpty()) {
            double nh = 40;
            for (String n : info.notes) nh += wrapH(u, n, w - 46) + 6;
            card(u, x, y, w, nh);
            u.text("GOOD TO KNOW", x + 16, y + 15, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
            double ny = y + 38;
            for (String n : info.notes) {
                u.rr(x + 18, ny + 7, 4, 4, 2, c(SOFT));
                ny = wrap(u, n, x + 30, ny, w - 46, 12.5f, c(SOFT)) + 6;
            }
            y += nh + 12;
        }
        List<String> rel = new ArrayList<>();
        if (cmd != null) for (String a : cmd.aliases()) rel.add("~" + a);
        if (info != null) rel.addAll(info.related);
        if (!rel.isEmpty()) {
            Font f = Fonts.mono(true, 12);
            double cx = x + 16, cy = y + 38, rows = 1;
            for (String r : rel) {
                double tw = u.width("/" + r.replace("~", ""), f) + 20;
                if (cx + tw > x + w - 16) {
                    cx = x + 16;
                    rows++;
                }
                cx += tw + 6;
            }
            double rh = 52 + rows * 34;
            card(u, x, y, w, rh);
            boolean anyAlias = cmd != null && !cmd.aliases().isEmpty();
            u.text(anyAlias ? "ALSO WRITTEN AS · RELATED" : "RELATED", x + 16, y + 15, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
            cx = x + 16;
            cy = y + 38;
            for (String r : rel) {
                boolean alias = r.startsWith("~");
                String t = "/" + r.replace("~", "");
                double tw = u.width(t, f) + 20;
                if (cx + tw > x + w - 16) {
                    cx = x + 16;
                    cy += 34;
                }
                String id = alias ? "cmd:noop" : "cmd:open:" + r;
                float hp = alias ? 0 : u.hp(id);
                u.rr(cx, cy, tw, 28, 14, c(0xffffff, alias ? 0.02f : 0.05f + 0.05f * hp));
                u.strokeRr(cx, cy, tw, 28, 14, c(0xffffff, 0.09f));
                u.textMid(t, cx + 10, cy + 14, f, c(alias ? SOFT : hp > 0 ? 0xbae6fd : LINK));
                if (!alias) u.hit(id, cx, cy, tw, 28, 14);
                cx += tw + 6;
            }
        }
    }

    private static double wrap(Ui u, String text, double x, double y, double w, float size, java.awt.Paint p) {
        Font f = Fonts.inter(Fonts.REGULAR, size);
        String line = "";
        double lh = size + 6;
        for (String word : text.split(" ")) {
            String t = line.isEmpty() ? word : line + " " + word;
            if (u.width(t, f) > w && !line.isEmpty()) {
                u.text(line, x, y, f, p);
                y += lh;
                line = word;
            } else line = t;
        }
        if (!line.isEmpty()) {
            u.text(line, x, y, f, p);
            y += lh;
        }
        return y;
    }

    private static double wrapH(Ui u, String text, double w) {
        Font f = Fonts.inter(Fonts.REGULAR, 12.5f);
        int lines = 1;
        String line = "";
        for (String word : text.split(" ")) {
            String t = line.isEmpty() ? word : line + " " + word;
            if (u.width(t, f) > w && !line.isEmpty()) {
                lines++;
                line = word;
            } else line = t;
        }
        return lines * 18.5;
    }

    // ================================================================== Eingaben

    /**
     * Klick. Rückgabe: null = nicht von hier; "" = erledigt; „open:NAME“ = Befehlsseite öffnen; „copy:ZEILE“;
     * „chat:ZEILE“ = in den Chat legen.
     */
    public static String action(MeepediaView.Model m, String id) {
        State s = m.cmds;
        MeepediaIndex idx = m.index;
        if (id.startsWith("cmd:open:")) return "open:" + id.substring(9);
        if (id.startsWith("cmd:copy:")) return "copy:" + id.substring(9);
        if (id.startsWith("cmd:chat:")) return "chat:" + id.substring(9);
        if (id.startsWith("cmd:topic:")) {
            String t = id.substring(10);
            s.topic = t.isEmpty() || t.equals(s.topic) ? null : t;
            s.listScroll = 0;
            return "";
        }
        if (id.equals("cmd:noop")) return "";
        if (!id.startsWith("cb:") || s.cmd == null) return null;
        String name = CommandIndex.canonical(s.cmd);
        CommandNode<CommandSourceStack> root = CommandIndex.node(idx, name);
        if (root == null) return "";
        String r = id.substring(3);
        if (r.equals("copy")) {
            s.copiedAt = System.currentTimeMillis();
            return "copy:" + line(s, name, used(s, root));
        }
        if (r.equals("chat")) return "chat:" + line(s, name, used(s, root));
        if (r.equals("reset")) {
            s.steps.clear();
            s.popup = -1;
            return "";
        }
        if (r.equals("pop:backdrop")) {
            s.popup = -1;
            return "";
        }
        if (r.equals("pop:panel")) return "";
        if (r.startsWith("pick:")) {
            String[] p = r.substring(5).split(":");
            int i = Integer.parseInt(p[0]), k = Integer.parseInt(p[1]);
            CommandNode<CommandSourceStack> parent = i == 0 ? root : s.steps.get(i - 1).node;
            var sib = kids(parent);
            if (k < sib.size() && (i >= s.steps.size() || sib.get(k) != s.steps.get(i).node)) {
                while (s.steps.size() > i) s.steps.remove(s.steps.size() - 1);
                add(s, idx, sib.get(k));
            }
            return "";
        }
        if (r.startsWith("lit:")) {
            openPop(s, "lit", Integer.parseInt(r.substring(4)));
            return "focus:pop";
        }
        if (r.startsWith("next:")) {
            CommandNode<CommandSourceStack> last = s.steps.isEmpty() ? root : s.steps.get(s.steps.size() - 1).node;
            var next = kids(last);
            String k = r.substring(5);
            if (k.equals("*")) {
                openPop(s, "lit", s.steps.size());
                return "focus:pop";
            }
            int n = Integer.parseInt(k);
            if (n < next.size()) add(s, idx, next.get(n));
            if (n < next.size() && next.get(n) instanceof ArgumentCommandNode<?, ?>) return "focus:step:" + (s.steps.size() - 1);
            return "";
        }
        if (r.startsWith("set:")) {
            String rest = r.substring(4);
            int c = rest.indexOf(':');
            int i = Integer.parseInt(rest.substring(0, c));
            if (i < s.steps.size() && s.steps.get(i).tf != null) s.steps.get(i).tf.setText(rest.substring(c + 1));
            return "";
        }
        if (r.startsWith("inc:") || r.startsWith("dec:")) {
            int i = Integer.parseInt(r.substring(4));
            if (i < s.steps.size() && s.steps.get(i).tf != null) {
                Step st = s.steps.get(i);
                try {
                    double v = Double.parseDouble(st.tf.text.trim());
                    v += r.startsWith("inc:") ? 1 : -1;
                    double[] bd = bounds(s, idx, ownerOf(s, name, i - 1, root, idx), i);
                    v = Math.max(bd[0], Math.min(bd[1], v));
                    st.tf.setText(fmt(v));
                } catch (NumberFormatException e) {
                    st.tf.setText("1");
                }
            }
            return "";
        }
        if (r.startsWith("nbt:")) {
            String[] p = r.substring(4).split(":");
            int i = Integer.parseInt(p[0]), k = Integer.parseInt(p[1]);
            if (i < s.steps.size() && s.steps.get(i).tf != null) {
                String[][] pr = nbtPresets(line(s, name, i) + " ");
                if (pr != null && k < pr.length) s.steps.get(i).tf.setText(toggleNbt(s.steps.get(i).tf.text, pr[k][1]));
            }
            return "";
        }
        if (r.startsWith("col:") || r.startsWith("sty:")) {
            String rest = r.substring(4);
            int c = rest.indexOf(':');
            int i = Integer.parseInt(rest.substring(0, c));
            String v = rest.substring(c + 1);
            if (i < s.steps.size()) {
                Step st = s.steps.get(i);
                if (r.startsWith("col:")) {
                    st.color = v.equals("none") || v.equals(st.color) ? null : v;
                    st.colorOpen = false;
                }
                else if (!st.styles.remove(v)) st.styles.add(v);
            }
            return "";
        }
        if (r.startsWith("colopen:")) {
            int i = Integer.parseInt(r.substring(8));
            if (i < s.steps.size()) s.steps.get(i).colorOpen = !s.steps.get(i).colorOpen;
            return "";
        }
        if (r.startsWith("rng:")) {
            String rest = r.substring(4);
            int c = rest.indexOf(':');
            int i = Integer.parseInt(rest.substring(0, c));
            String[] v = rest.substring(c + 1).split("\\.\\.", -1);
            if (i < s.steps.size() && v.length == 2) {
                s.steps.get(i).lo.setText(v[0]);
                s.steps.get(i).hi.setText(v[1]);
            }
            return "";
        }
        if (r.startsWith("browse:")) {
            openPop(s, "value", Integer.parseInt(r.substring(7)));
            return "focus:pop";
        }
        if (r.startsWith("ench:")) {
            openPop(s, "ench", Integer.parseInt(r.substring(5)));
            return "focus:pop";
        }
        if (r.startsWith("comp:")) {
            openPop(s, "comp", Integer.parseInt(r.substring(5)));
            return "focus:pop";
        }
        if (r.startsWith("compdel:")) {
            String rest = r.substring(8);
            int c = rest.indexOf(':');
            int i = Integer.parseInt(rest.substring(0, c));
            if (i < s.steps.size()) s.steps.get(i).compTf.setText(ItemData.remove(s.steps.get(i).compTf.text, rest.substring(c + 1)));
            return "";
        }
        if (r.startsWith("bnbt:")) {
            String[] p = r.substring(5).split(":");
            int i = Integer.parseInt(p[0]), k = Integer.parseInt(p[1]);
            if (i < s.steps.size() && s.steps.get(i).tf != null && k < NBT_BLOCK.length) {
                TextField t = s.steps.get(i).tf;
                String v = t.text.trim();
                int b = v.indexOf('{');
                String head = b < 0 ? v : v.substring(0, b), nbt = b < 0 ? "" : v.substring(b);
                t.setText(head + toggleNbt(nbt, NBT_BLOCK[k][1]));
            }
            return "";
        }
        if (r.startsWith("name:")) {
            int i = Integer.parseInt(r.substring(5));
            if (i < s.steps.size()) s.steps.get(i).nameOn = true;
            return "focus:name:" + i;
        }
        if (r.startsWith("enchedit:")) {
            // eigene Stufe eingeben (Item-Komponente erlaubt 1–255; /enchant selbst bleibt bei der normalen Höchststufe)
            String[] p = r.substring(9).split(":");
            int i = Integer.parseInt(p[0]), k = Integer.parseInt(p[1]);
            if (i < s.steps.size() && k < s.steps.get(i).ench.size()) {
                String[] e = s.steps.get(i).ench.get(k);
                TextField t = new TextField(e[1], "1–255", 3);
                t.selectAll();
                s.steps.get(i).enchTf.put(e[0], t);
                return "focus:ench:" + i + ":" + k;
            }
            return "";
        }
        if (r.startsWith("enchlvl:") || r.startsWith("enchdel:")) {
            String[] p = r.substring(8).split(":");
            int i = Integer.parseInt(p[0]), k = Integer.parseInt(p[1]);
            if (i < s.steps.size() && k < s.steps.get(i).ench.size()) {
                var list = s.steps.get(i).ench;
                if (r.startsWith("enchdel:")) s.steps.get(i).enchTf.remove(list.remove(k)[0]);
                else {
                    String[] e = list.get(k);
                    int max = CommandIndex.maxLevel(idx, e[0]);
                    int lvl = Integer.parseInt(e[1]) + 1;
                    if (lvl > (max > 0 ? max : 10)) lvl = 1;
                    e[1] = Integer.toString(lvl);
                }
            }
            return "";
        }
        if (r.startsWith("ac:")) {
            int k = Integer.parseInt(r.substring(3));
            acceptAc(s, k);
            return "unfocus";
        }
        if (r.startsWith("choose:")) {
            int k = Integer.parseInt(r.substring(7));
            if (k < s.popItems.size()) {
                String v = s.popItems.get(k)[0];
                int i = s.popStep;
                switch (s.popMode) {
                    case "lit" -> {
                        CommandNode<CommandSourceStack> parent = i == 0 ? root : s.steps.get(Math.min(i, s.steps.size()) - 1).node;
                        for (var n : kids(parent)) if (n.getName().equals(v) && n instanceof LiteralCommandNode<?>) {
                            while (s.steps.size() > i) s.steps.remove(s.steps.size() - 1);
                            add(s, idx, n);
                            break;
                        }
                    }
                    case "comp" -> {
                        if (i < s.steps.size()) {
                            Step st = s.steps.get(i);
                            st.compTf.setText(ItemData.add(st.compTf.text, ItemData.snippet(v, st.tf.text.trim())));
                        }
                    }
                    case "ench" -> {
                        if (i < s.steps.size()) {
                            var list = s.steps.get(i).ench;
                            boolean has = false;
                            for (String[] e : list) if (e[0].equals(v)) has = true;
                            if (!has) list.add(new String[]{v, Integer.toString(Math.max(1, CommandIndex.maxLevel(idx, v)))});
                        }
                    }
                    default -> {
                        if (i < s.steps.size() && s.steps.get(i).tf != null) s.steps.get(i).tf.setText(v);
                    }
                }
            }
            s.popup = -1;
            return "unfocus";
        }
        return "";
    }

    private static void openPop(State s, String mode, int step) {
        s.popup = 1;
        s.popMode = mode;
        s.popStep = step;
        s.popSearch.setText("");
        s.popScroll = 0;
        s.popTarget = 0;
        s.popAllKey = null;
    }

    /** läuft gerade eine weiche Bewegung (Liste im Auswahlfenster)? */
    public static boolean animating(State s) {
        return s.popup >= 0 && Math.abs(s.popTarget - s.popScroll) > 0.5;
    }

    private static void acceptAc(State s, int k) {
        if (s.acStep < 0 || s.acStep >= s.steps.size() || k >= s.acItems.size()) return;
        Step st = s.steps.get(s.acStep);
        if (st.tf != null) {
            st.tf.setText(s.acItems.get(k));
            st.tf.end(false);
        }
        s.acSel = 0;
    }

    /** Tasten im Baukasten: Vorschläge mit ↑ ↓ wählen, Tab/Enter übernimmt. true = verbraucht */
    public static boolean key(MeepediaView.Model m, TextField tf, int key) {
        State s = m.cmds;
        if (s.acStep < 0 || s.acStep >= s.steps.size() || s.steps.get(s.acStep).tf != tf || s.acItems.isEmpty()) return false;
        switch (key) {
            case com.mojang.blaze3d.platform.InputConstants.KEY_DOWN -> s.acSel = (s.acSel + 1) % s.acItems.size();
            case com.mojang.blaze3d.platform.InputConstants.KEY_UP -> s.acSel = (s.acSel + s.acItems.size() - 1) % s.acItems.size();
            case com.mojang.blaze3d.platform.InputConstants.KEY_TAB, com.mojang.blaze3d.platform.InputConstants.KEY_RETURN, com.mojang.blaze3d.platform.InputConstants.KEY_NUMPADENTER -> acceptAc(s, s.acSel);
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Mausrad. true = verbraucht */
    public static boolean scroll(MeepediaView.Model m, double vx, double vy, double amount) {
        State s = m.cmds;
        if (s.popup >= 0 && s.popBox != null) {
            s.popTarget -= amount * (s.popMode.equals("lit") ? 46 : 36) * 1.5;
            return true;
        }
        if (s.cmd != null && in(s.pageBox, vx, vy)) {
            s.pageScroll = Math.max(0, Math.min(Math.max(0, s.pageH - s.pageView), s.pageScroll - amount * 40));
            return true;
        }
        if (s.cmd == null && in(s.listBox, vx, vy)) {
            s.listScroll = Math.max(0, Math.min(Math.max(0, s.listH - s.listView), s.listScroll - amount * 40));
            return true;
        }
        return false;
    }

    private static boolean in(double[] b, double x, double y) {
        return b != null && x >= b[0] && x <= b[0] + b[2] && y >= b[1] && y <= b[1] + b[3];
    }

    /** Enter in der Suche: ersten Treffer öffnen */
    public static String submit(MeepediaView.Model m, TextField tf) {
        State s = m.cmds;
        if (tf == s.search) {
            var f = CommandIndex.search(m.index, s.search.text);
            return f.isEmpty() ? "" : "open:" + f.get(0).cmd().name();
        }
        if (tf == s.popSearch && s.popup >= 0 && !s.popItems.isEmpty()) return action(m, "cb:choose:0");
        for (Step st : s.steps) if (st.tf == tf || st.nameTf == tf) return "unfocus";
        return null;
    }
}
