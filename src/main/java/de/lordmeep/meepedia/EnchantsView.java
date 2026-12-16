package de.lordmeep.meepedia;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.Font;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.Enchants;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.page.EnchantPages;

import net.minecraft.resources.Identifier;

/** Verzauberungen: Liste wie bei Strukturen und Biomen, nach Item-Art gruppiert; jede Zeile öffnet die Seite der Verzauberung. */
public final class EnchantsView {
    private EnchantsView() {}

    public static final class State {
        public String tab = "All";

        public String key() {
            return tab;
        }
    }

    static final String[] GROUPS = {"Armor", "Weapons", "Tools", "Bows", "Trident", "Mace", "Fishing", "Any item", "Curses"};

    /** Zeile einmal berechnet: Name, Gruppe, Unterzeile */
    private record Row(Identifier id, String name, String group, String sub, int tint) {}

    private static List<Row> rows;
    private static MeepediaIndex rowsFor;

    private static synchronized List<Row> rows(MeepediaIndex idx) {
        if (rowsFor == idx && rows != null) return rows;
        Enchants en = idx.enchants;
        List<Row> out = new ArrayList<>();
        for (Enchants.Ench e : en.all.values()) {
            Identifier id = e.id();
            String g = EnchantPages.group(idx, e);
            List<String> parts = new ArrayList<>();
            var items = en.items(idx, e, "supported_items");
            if (!items.isEmpty()) parts.add(Enchants.itemKinds(items, 4));
            List<String> src = new ArrayList<>();
            if (en.in(id, "in_enchanting_table")) src.add("Enchanting table");
            if (en.in(id, "tradeable")) src.add("Librarian");
            if (en.in(id, "treasure")) src.add("loot");
            if (!src.isEmpty()) parts.add(String.join(", ", src));
            List<Identifier> conf = en.conflicts(e);
            if (!conf.isEmpty()) {
                List<String> names = new ArrayList<>();
                for (Identifier c : conf) if (names.size() < 2) names.add(Enchants.name(c));
                parts.add("not with " + String.join(", ", names) + (conf.size() > 2 ? " …" : ""));
            }
            int tint = en.in(id, "curse") ? 0xf87171 : en.in(id, "treasure") ? 0xfcd34d : 0xc4b5fd;
            out.add(new Row(id, Enchants.name(id), g, String.join(" · ", parts), tint));
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        rowsFor = idx;
        return rows = out;
    }

    public static void draw(Ui u, MeepediaView.Model m, double cx, double top, double cw, double vh) {
        MeepediaIndex idx = m.index;
        State st = m.enchants;
        List<Row> all = rows(idx);
        u.text("Enchantments", cx, top + 4, Fonts.display(24), c(TEXT_BRIGHT));
        double fw = Math.min(300, cw * 0.45);
        u.textField("f:filter", cx + cw - fw, top, fw, 40, m.filter, Fonts.inter(Fonts.MEDIUM, 13.5f), null, 0, 38);
        u.drawIcon("search", cx + cw - fw + 13, top + 12, 16, c(MUTED), 2f);
        // Tabs nach Item-Art
        Map<String, Integer> counts = new HashMap<>();
        for (Row r : all) counts.merge(r.group(), 1, Integer::sum);
        Theme.Accent a = Theme.accent();
        Font cf = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
        double px = cx, py = top + 56;
        List<String> tabs = new ArrayList<>();
        tabs.add("All");
        for (String g : GROUPS) if (counts.containsKey(g)) tabs.add(g);
        for (String t : tabs) {
            String id = "ench:tab:" + t, label = t.equals("All") ? "All · " + all.size() : t;
            boolean on = t.equals(st.tab);
            float hp = u.hp(id);
            double pw = u.width(label, cf) + 26;
            if (px + pw > cx + cw && px > cx) {
                px = cx;
                py += 38;
            }
            u.rr(px, py, pw, 30, 15, on ? c(a.c1(), 0.20f + 0.06f * hp) : c(0xffffff, 0.04f + 0.06f * hp));
            u.strokeRr(px, py, pw, 30, 15, on ? c(lighten(a.c1()), 0.55f) : c(0xffffff, 0.09f + 0.10f * hp));
            u.textMid(label, px + 13, py + 15, cf, c(on || hp > 0 ? TEXT_BRIGHT : SOFT));
            u.hit(id, px, py, pw, 30, 15);
            px += pw + 8;
        }
        // Liste
        String q = m.filter == null ? "" : m.filter.text.trim().toLowerCase(Locale.ROOT);
        Map<String, List<Row>> groups = new LinkedHashMap<>();
        for (String g : GROUPS) groups.put(g, new ArrayList<>());
        for (Row r : all) {
            if (!st.tab.equals("All") && !st.tab.equals(r.group())) continue;
            if (!q.isEmpty() && !r.name().toLowerCase(Locale.ROOT).contains(q) && !r.id().getPath().contains(q.replace(' ', '_'))) continue;
            groups.computeIfAbsent(r.group(), k -> new ArrayList<>()).add(r);
        }
        double vy = py + 44, viewH = vh - vy - 16, rh = MeepediaView.LIST_ROW_H + 8, gh = 40;
        double contentH = 0;
        for (var l : groups.values()) if (!l.isEmpty()) contentH += gh + l.size() * rh;
        Rectangle2D view = new Rectangle2D.Double(cx - 4, vy, cw + 8, viewH);
        m.listMax = Math.max(0, contentH - viewH);
        m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll));
        Shape keep = u.g.getClip();
        u.g.clip(view);
        double y = vy - CommandsView.snap(u, m.listScroll);
        if (contentH == 0) u.text("No enchantment matches “" + m.filter.text.trim() + "”.", cx, vy + 10, Fonts.inter(Fonts.MEDIUM, 14), c(MUTED));
        for (var e : groups.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            if (y + gh >= vy && y <= vy + viewH)
                u.text(e.getKey().toUpperCase(Locale.ROOT) + "  ·  " + e.getValue().size(), cx + 4, y + 16, Fonts.inter(Fonts.SEMIBOLD, 11.5f),
                        c(e.getKey().equals("Curses") ? 0xfca5a5 : MUTED));
            y += gh;
            for (Row r : e.getValue()) {
                if (y + rh >= vy && y <= vy + viewH) {
                    var en = idx.enchants.all.get(r.id());
                    String title = r.name() + (en != null && en.maxLevel() > 1 ? "  " + Enchants.roman(en.maxLevel()) : "");
                    MeepediaView.listRow(u, "go:enchant:" + r.id(), cx, y, cw - 14, MeepediaView.LIST_ROW_H, "star", "minecraft:enchanted_book", r.tint(), title, r.sub(), view);
                }
                y += rh;
            }
        }
        u.g.setClip(keep);
        if (m.listMax > 0) u.scrollbar("list", cx + cw - 6, vy, viewH, contentH, m.listScroll, m.listMax, 4, false);
    }

    public static boolean action(MeepediaView.Model m, String id) {
        if (!id.startsWith("ench:tab:")) return false;
        if (!id.substring(9).equals(m.enchants.tab)) {
            m.enchants.tab = id.substring(9);
            m.listScroll = 0;
        }
        return true;
    }
}
