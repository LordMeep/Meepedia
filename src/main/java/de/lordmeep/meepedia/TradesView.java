package de.lordmeep.meepedia;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.Font;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.Names;
import de.lordmeep.meepedia.data.Trades;
import de.lordmeep.meepedia.data.Trades.Level;
import de.lordmeep.meepedia.data.Trades.Prof;
import de.lordmeep.meepedia.data.Trades.Stack;
import de.lordmeep.meepedia.data.Trades.Trade;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Villager-Handel: links die Berufe, in der Mitte die Stufen als Blöcke (zwei nebeneinander, nur dieser Teil scrollt),
 * rechts „Who sells …?“ und wie Stufen und XP funktionieren.
 */
public final class TradesView {
    private TradesView() {}

    public static final class State {
        public String sel;
        public double pageScroll, pageMax;
        /** Grenzen für das Mausrad: links Liste, Mitte Stufen */
        public double listRight = -1, midRight = -1;

        /** offene Liste aller Bücher eines Buch-Angebots (null = zu) */
        public Trade books;
        public double bookScroll, bookMax, bookTarget;
        long bookT;
        public double[] bookBox;
        /** Suche in der Bücherliste (vom Screen gesetzt) */
        public de.lordmeep.meep.ui.TextField bookFilter;

        public String key() {
            return sel + "|" + Math.round(pageScroll * 2) + "|" + (books == null ? "-" : books.id() + "@" + Math.round(bookScroll * 2));
        }
    }

    /** 1 = rechte Spalte offen, 0 = schmal (die Bereichsleiste links ist dann offen) */
    public static float asideP = 1f;

    static final double LIST_W = 206, SIDE_W = 250, SLIM_W = 84, GAP = 20, ROW_H = 42, SLOT = 44, TRADE_W = 420, TRADE_H = 62;

    static final Map<String, String> WORKSTATION = Map.ofEntries(
            Map.entry("armorer", "minecraft:blast_furnace"), Map.entry("butcher", "minecraft:smoker"), Map.entry("cartographer", "minecraft:cartography_table"),
            Map.entry("cleric", "minecraft:brewing_stand"), Map.entry("farmer", "minecraft:composter"), Map.entry("fisherman", "minecraft:barrel"),
            Map.entry("fletcher", "minecraft:fletching_table"), Map.entry("leatherworker", "minecraft:cauldron"), Map.entry("librarian", "minecraft:lectern"),
            Map.entry("mason", "minecraft:stonecutter"), Map.entry("shepherd", "minecraft:loom"), Map.entry("toolsmith", "minecraft:smithing_table"),
            Map.entry("weaponsmith", "minecraft:grindstone"));

    static final String[][] LEVELS = {
            {"level_1", "Novice", "8b949e", "start"}, {"level_2", "Apprentice", "86efac", "10 XP"}, {"level_3", "Journeyman", "7dd3fc", "70 XP"},
            {"level_4", "Expert", "c4b5fd", "150 XP"}, {"level_5", "Master", "fcd34d", "250 XP"},
            {"buying", "Buys from you", "86efac", ""}, {"common", "Sells", "7dd3fc", ""}, {"uncommon", "Sells (rare)", "c4b5fd", ""}};

    // ------------------------------------------------------------------ Zeichnen

    public static void draw(Ui u, MeepediaView.Model m, double x, double top, double w, double vh) {
        Trades t = m.index.trades;
        State st = m.trades;
        List<Prof> all = sorted(t);
        if (all.isEmpty()) {
            u.text("No villager trades found in your game's data.", x, top + 10, Fonts.inter(Fonts.MEDIUM, 14), c(MUTED));
            return;
        }
        if (st.sel == null || !t.profs.containsKey(st.sel)) st.sel = t.profs.containsKey("minecraft:librarian") ? "minecraft:librarian" : all.get(0).id;
        double bottom = vh - 16, h = bottom - top;
        list(u, m, all, x, top, LIST_W, h);
        st.listRight = x + LIST_W + GAP / 2;
        float q = 1f - Math.max(0f, Math.min(1f, asideP));
        double sw = SIDE_W - (SIDE_W - SLIM_W) * q;
        double mx = x + LIST_W + GAP, mw = w - LIST_W - GAP - sw - GAP;
        middle(u, m, t.profs.get(st.sel), mx, top, mw, h);
        st.midRight = mx + mw + GAP / 2;
        double sx = x + w - sw;
        if (q < 0.5f) {
            Shape k2 = u.g.getClip();
            u.g.clip(new Rectangle2D.Double(sx - 2, 0, sw + 4, vh));
            int before = u.f.items.size();
            side(u, m, t, sx, top, SIDE_W, h);
            u.g.setClip(k2);
            Rectangle2D keepR = new Rectangle2D.Double(sx - 2, 0, sw + 4, vh);
            for (int i = u.f.items.size() - 1; i >= before; i--) {
                var ic = u.f.items.get(i);
                if (!keepR.contains(ic.x(), ic.y(), ic.size(), ic.size())) u.f.items.remove(i);
            }
        } else {
            float hp = u.hp("ore:railclose");
            double sh = 120;
            u.rr(sx, top, sw, sh, 16, c(0x0d1117, 0.78f + 0.08f * hp));
            u.strokeRr(sx, top, sw, sh, 16, c(0xffffff, 0.08f + 0.08f * hp));
            u.drawIcon("search", sx + sw / 2 - 11, top + 28, 22, c(SOFT), 2f);
            u.drawIcon("chevron-left", sx + sw / 2 - 9, top + 78, 18, c(hp > 0 ? TEXT_BRIGHT : DIM), 2.2f);
            u.hit("ore:railclose", sx, top, sw, sh, 16);
        }
        st.bookBox = null;
        if (st.books != null) books(u, m, st.books, x, top, w, h);
    }

    // ---------- alle Bücher eines Buch-Angebots

    /** eine Zeile der Bücherliste, einmal berechnet (Name, Preise je Stufe) */
    private record BookRow(Identifier id, String name, String lower, boolean dbl, boolean curse, String[] prices) {}

    private static List<BookRow> bookRows;
    private static Trade bookRowsFor;

    private static List<BookRow> bookRows(MeepediaView.Model m, Trade t) {
        if (bookRowsFor == t && bookRows != null) return bookRows;
        var en = m.index.enchants;
        java.util.Set<Identifier> dbl = en.set(t.doubleTag()), curses = en.set("#minecraft:curse");
        int base = t.wants().isEmpty() ? 0 : t.wants().get(0).count();
        List<BookRow> rows = new ArrayList<>();
        for (Identifier id : en.set(t.enchOptions())) {
            var e = en.all.get(id);
            if (e == null) continue;
            boolean d = dbl.contains(id);
            String[] prices = new String[e.maxLevel()];
            for (int lv = 1; lv <= e.maxLevel(); lv++) {
                int lo = base + 2 + 3 * lv, hi = base + 6 + 13 * lv;
                if (d) {
                    lo *= 2;
                    hi *= 2;
                }
                lo = Math.min(64, lo);
                hi = Math.min(64, hi);
                prices[lv - 1] = lo == hi ? Integer.toString(lo) : lo + "\u2013" + hi;
            }
            String name = de.lordmeep.meepedia.data.Enchants.name(id);
            rows.add(new BookRow(id, name, name.toLowerCase(Locale.ROOT), d, curses.contains(id), prices));
        }
        rows.sort((x, y) -> x.name().compareToIgnoreCase(y.name()));
        bookRowsFor = t;
        return bookRows = rows;
    }

    private static void books(Ui u, MeepediaView.Model m, Trade t, double ax, double ay, double aw, double ah) {
        State st = m.trades;
        String q = st.bookFilter == null ? "" : st.bookFilter.text.trim().toLowerCase(Locale.ROOT);
        List<BookRow> ench = new ArrayList<>(), curse = new ArrayList<>();
        for (BookRow r : bookRows(m, t)) if (q.isEmpty() || r.lower().contains(q)) (r.curse() ? curse : ench).add(r);
        double rh = 44, gh = 34, head = 112;
        double w = Math.min(860, aw - 40), h = ah - 10;
        double x = ax + (aw - w) / 2, y = ay + 4;
        // Hintergrund abdunkeln; ein Klick daneben schließt
        u.rr(0, 0, u.f.vw, u.f.vh, 0, c(0x000000, 0.45f));
        u.hit("trade:books:close", 0, 0, u.f.vw, u.f.vh, 0);
        u.f.items.clear(); // nichts von der Seite darunter durchscheinen lassen
        for (int i = 0; i < 3; i++) u.rr(x, y, w, h, 18, c(0x0f141b, 0.97f));
        u.strokeRr(x, y, w, h, 18, c(0xc084fc, 0.30f));
        u.hit("passive:books", x, y, w, h, 18);
        st.bookBox = new double[]{x, y, w, h};
        u.f.item("minecraft:enchanted_book", x + 20, y + 18, 32, null);
        String prof = m.index.trades.profs.containsKey(st.sel) ? name(m.index.trades.profs.get(st.sel)) : "villager";
        u.text("Every book the " + prof + " can sell", x + 66, y + 16, Fonts.display(19), c(TEXT_BRIGHT));
        u.text("Each offer is one random book at a random level. You pay emeralds plus 1 book.", x + 66, y + 44, Fonts.inter(Fonts.REGULAR, 12.5f), c(SOFT));
        u.text("Treasure books cost double (purple) \u00b7 never more than 64 emeralds \u00b7 cheaper with good reputation", x + 66, y + 64,
                Fonts.inter(Fonts.REGULAR, 11.5f), c(MUTED));
        float ch = u.hp("trade:books:close:x");
        u.rr(x + w - 44, y + 14, 30, 30, 15, c(0xffffff, 0.06f + 0.08f * ch));
        u.drawIcon("close", x + w - 37, y + 21, 16, c(ch > 0 ? TEXT_BRIGHT : SOFT), 2f);
        u.hit("trade:books:close:x", x + w - 44, y + 14, 30, 30, 15);
        // Suche
        double sw = 240;
        if (st.bookFilter != null) {
            u.textField("f:books", x + w - 56 - sw, y + 12, sw, 34, st.bookFilter, Fonts.inter(Fonts.MEDIUM, 13f), null, 0, 32);
            u.drawIcon("search", x + w - 56 - sw + 11, y + 21, 15, c(MUTED), 2f);
        }
        // Liste: Verzauberungen, dann Flüche
        double vy = y + head - 18, viewH = h - head + 14;
        Rectangle2D view = new Rectangle2D.Double(x, vy, w, viewH);
        double contentH = (ench.isEmpty() ? 0 : gh + ench.size() * rh) + (curse.isEmpty() ? 0 : gh + curse.size() * rh) + 8;
        st.bookMax = Math.max(0, contentH - viewH);
        // weich zum Ziel gleiten (wie die Auswahllisten bei den Befehlen); Leiste gezogen → direkt dorthin
        double dragged = u.scrollFor("books", Double.NaN);
        if (!Double.isNaN(dragged)) st.bookTarget = st.bookScroll = dragged;
        st.bookTarget = Math.max(0, Math.min(st.bookMax, st.bookTarget));
        long now = System.nanoTime();
        double dt = st.bookT == 0 || now - st.bookT > 100_000_000L ? 0.016 : (now - st.bookT) / 1e9;
        st.bookT = now;
        double diff = st.bookTarget - st.bookScroll;
        if (Math.abs(diff) < 0.5 || de.lordmeep.meep.ui.Theme.reducedMotion) st.bookScroll = st.bookTarget;
        else st.bookScroll += diff * (1 - Math.exp(-dt * 16));
        st.bookScroll = Math.max(0, Math.min(st.bookMax, st.bookScroll));
        Shape keep = u.g.getClip();
        u.g.clip(view);
        double ry = vy - CommandsView.snap(u, st.bookScroll);
        if (ench.isEmpty() && curse.isEmpty()) u.text("No book matches \u201c" + st.bookFilter.text.trim() + "\u201d.", x + 24, vy + 12, Fonts.inter(Fonts.MEDIUM, 13.5f), c(MUTED));
        ry = bookGroup(u, "ENCHANTMENTS", ench, x, ry, w, rh, gh, view);
        bookGroup(u, "CURSES", curse, x, ry, w, rh, gh, view);
        u.g.setClip(keep);
        if (st.bookMax > 0) u.scrollbar("books", x + w - 10, vy, viewH, contentH, st.bookScroll, st.bookMax, 4, false);
    }

    private static double bookGroup(Ui u, String title, List<BookRow> rows, double x, double ry, double w, double rh, double gh, Rectangle2D view) {
        if (rows.isEmpty()) return ry;
        if (ry + gh >= view.getY() && ry <= view.getMaxY())
            u.text(title + "  \u00b7  " + rows.size(), x + 24, ry + 12, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(title.equals("CURSES") ? 0xfca5a5 : MUTED));
        ry += gh;
        Font nf = Fonts.inter(Fonts.SEMIBOLD, 13.5f), lf = Fonts.inter(Fonts.BOLD, 11.5f), pf = Fonts.inter(Fonts.MEDIUM, 12.5f);
        for (BookRow r : rows) {
            if (ry + rh >= view.getY() && ry <= view.getMaxY()) {
                int tint = r.curse() ? 0xf87171 : r.dbl() ? 0xc084fc : 0xffffff;
                String link = "go:enchant:" + r.id();
                float hp = u.hp(link);
                u.rr(x + 12, ry + 2, w - 24, rh - 4, 10, c(tint, (tint == 0xffffff ? 0.03f : 0.07f) + 0.05f * hp));
                Rectangle2D hr = new Rectangle2D.Double(x + 12, ry + 2, w - 24, rh - 4).createIntersection(view);
                if (hr.getHeight() > 0) u.hit(link, hr.getX(), hr.getY(), hr.getWidth(), hr.getHeight(), 10);
                u.f.item("minecraft:enchanted_book", x + 22, ry + 11, 20, view);
                u.text(u.fit(r.name(), nf, 190), x + 52, ry + 12, nf, c(r.curse() ? 0xfecaca : r.dbl() ? 0xe9d5ff : TEXT_BRIGHT));
                double cx = x + 250;
                for (int lv = 1; lv <= r.prices().length; lv++) {
                    String lvl = de.lordmeep.meepedia.data.Enchants.roman(lv), price = r.prices()[lv - 1];
                    double cw = u.width(lvl, lf) + u.width(price, pf) + 44;
                    if (cx + cw > x + w - 20) break;
                    u.rr(cx, ry + 8, cw, rh - 16, 14, c(0xffffff, 0.05f));
                    double tx = cx + 10 + u.text(lvl, cx + 10, ry + 14, lf, c(MUTED)) + 6;
                    u.f.item("minecraft:emerald", tx, ry + 13, 16, view);
                    u.text(price, tx + 20, ry + 13, pf, c(TEXT_BRIGHT));
                    cx += cw + 8;
                }
            }
            ry += rh;
        }
        return ry;
    }

    private static List<Prof> sorted(Trades t) {
        List<Prof> l = new ArrayList<>(t.profs.values());
        // Villager alphabetisch, der Wandering Trader ans Ende
        l.sort((a, b) -> {
            boolean wa = a.path().equals("wandering_trader"), wb = b.path().equals("wandering_trader");
            if (wa != wb) return wa ? 1 : -1;
            return name(a).compareToIgnoreCase(name(b));
        });
        return l;
    }

    // ---------- Berufe links

    private static void list(Ui u, MeepediaView.Model m, List<Prof> all, double x, double y, double w, double h) {
        Theme.Accent a = Theme.accent();
        u.rr(x, y, w, h, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, y, w, h, 16, c(0xffffff, 0.08f));
        u.hit("passive:tradelist", x, y, w, h, 16);
        u.text("PROFESSIONS", x + 16, y + 14, Fonts.inter(Fonts.SEMIBOLD, 11), c(DIM));
        double vy = y + 36, viewH = h - 42;
        Rectangle2D view = new Rectangle2D.Double(x, vy, w, viewH);
        double contentH = all.size() * ROW_H + 4;
        m.listMax = Math.max(0, contentH - viewH);
        m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll));
        Shape keep = u.g.getClip();
        u.g.clip(view);
        double ry = vy - CommandsView.snap(u, m.listScroll);
        Font nf = Fonts.inter(Fonts.SEMIBOLD, 13), sf = Fonts.inter(Fonts.REGULAR, 11);
        for (Prof p : all) {
            if (ry + ROW_H >= vy && ry <= vy + viewH) {
                String id = "trade:sel:" + p.id;
                boolean on = p.id.equals(m.trades.sel);
                float hp = u.hp(id);
                if (on || hp > 0) u.rr(x + 8, ry + 1, w - 18, ROW_H - 2, 10, on ? c(a.c1(), 0.18f + 0.06f * hp) : c(0xffffff, 0.05f * hp));
                if (on) u.rr(x + 8, ry + 11, 3, ROW_H - 22, 2, c(lighten(a.c1())));
                u.f.item(icon(p), x + 18, ry + 10, 22, view);
                u.text(u.fit(name(p), nf, w - 70), x + 50, ry + 5, nf, c(on ? TEXT_BRIGHT : hp > 0 ? TEXT : SOFT));
                u.text(u.fit(station(p), sf, w - 70), x + 50, ry + 23, sf, c(MUTED));
                Rectangle2D hr = new Rectangle2D.Double(x + 8, ry + 1, w - 18, ROW_H - 2).createIntersection(view);
                if (hr.getHeight() > 0) u.hit(id, hr.getX(), hr.getY(), hr.getWidth(), hr.getHeight(), 10);
            }
            ry += ROW_H;
        }
        u.g.setClip(keep);
        if (m.listMax > 0) u.scrollbar("list", x + w - 9, vy, viewH, contentH, m.listScroll, m.listMax, 4, false);
    }

    // ---------- Mitte: Kopf + Stufen

    private static void middle(Ui u, MeepediaView.Model m, Prof p, double x, double y, double w, double h) {
        State st = m.trades;
        // Kopf
        u.rr(x, y, 56, 56, 14, c(0xffffff, 0.06f));
        u.f.item(icon(p), x + 10, y + 10, 36, null);
        u.text(u.fit(name(p), Fonts.display(22), w - 70), x + 70, y + 2, Fonts.display(22), c(TEXT_BRIGHT));
        u.text(u.fit(summary(p), Fonts.inter(Fonts.REGULAR, 13), w - 70), x + 70, y + 34, Fonts.inter(Fonts.REGULAR, 13), c(SOFT));
        double cy = y + 72;
        String ws = WORKSTATION.get(p.path());
        if (ws != null) {
            Font chf = Fonts.inter(Fonts.MEDIUM, 12.5f);
            String label = "Workstation: " + Trades.itemName(ws);
            double cwid = u.width(label, chf) + 40;
            String hid = "go:item:" + ws;
            float hp = u.hp(hid);
            u.rr(x, cy - 6, cwid, 26, 13, c(0xffffff, 0.06f + 0.06f * hp));
            u.f.item(ws, x + 6, cy - 2, 18, null);
            u.text(label, x + 30, cy, chf, c(hp > 0 ? TEXT_BRIGHT : SOFT));
            u.hit(hid, x, cy - 6, cwid, 26, 13);
            cy += 34;
        } else cy += 6;

        // Stufen: zwei nebeneinander, nur dieser Bereich scrollt
        double vy = cy, viewH = y + h - vy;
        Rectangle2D view = new Rectangle2D.Double(x - 4, vy, w + 8, viewH);
        st.pageScroll = u.scrollFor("tradepage", st.pageScroll);
        Shape keep = u.g.getClip();
        u.g.clip(view);
        double y0 = vy - CommandsView.snap(u, st.pageScroll), ly = y0;
        // alle Stufen untereinander, die Angebote einer Stufe nebeneinander in breiten Karten
        for (Level l : p.levels) ly += level(u, l, x, ly, w - 14, view) + 20;
        u.g.setClip(keep);
        double contentH = ly - y0;
        st.pageMax = Math.max(0, contentH - viewH);
        st.pageScroll = Math.max(0, Math.min(st.pageMax, st.pageScroll));
        if (st.pageScroll < st.pageMax - 1)
            u.rr(x - 4, vy + viewH - 30, w - 10, 30, 0, Ui.lg(0, vy + viewH - 30, 0, vy + viewH, Ui.alpha(0x0b0f14, 0f), Ui.alpha(0x0b0f14, 0.9f)));
        if (st.pageMax > 0) u.scrollbar("tradepage", x + w - 6, vy, viewH, contentH, st.pageScroll, st.pageMax, 4, false);
    }

    /** Ein Block: Stufe, XP und wie viele Angebote man bekommt, dann alle möglichen Angebote. Liefert die Höhe. */
    private static double level(Ui u, Level l, double x, double y, double w, Rectangle2D view) {
        String[] info = levelInfo(l.key());
        int col = Integer.parseInt(info[2], 16);
        Font lf = Fonts.inter(Fonts.BOLD, 11.5f);
        double tw = u.text(info[1].toUpperCase(Locale.ROOT), x, y, lf, c(col));
        String sub = (info[3].isEmpty() ? "" : info[3] + " · ") + l.amount() + (l.amount() == l.trades().size() ? (l.amount() == 1 ? " offer" : " offers") : " of these");
        u.text(sub, x + tw + 10, y + 1, Fonts.inter(Fonts.REGULAR, 11.5f), c(DIM));
        double top = y + 24, gap = 10;
        int cols = Math.max(1, (int) ((w + gap) / (TRADE_W + gap)));
        double cw = (w - gap * (cols - 1)) / cols;
        int n = l.trades().size();
        for (int i = 0; i < n; i++) {
            double rx = x + (i % cols) * (cw + gap), ry = top + (i / cols) * (TRADE_H + gap);
            if (ry + TRADE_H >= view.getY() && ry <= view.getMaxY()) row(u, l.trades().get(i), rx, ry, cw, view);
        }
        int rows = (n + cols - 1) / cols;
        return top - y + rows * (TRADE_H + gap) - gap;
    }

    private static void row(Ui u, Trade t, double x, double y, double w, Rectangle2D view) {
        double h = TRADE_H;
        // Buch-Angebot: die ganze Karte öffnet die Liste aller Bücher mit Preisen
        String click = t.bookList() ? "trade:books:" + t.id() : null;
        float hp = click == null ? 0f : u.hp(click);
        u.rr(x, y, w, h, 11, t.special() ? c(0xc084fc, 0.07f + 0.06f * hp) : c(0xffffff, 0.03f));
        u.strokeRr(x, y, w, h, 11, t.special() ? c(0xc084fc, 0.25f + 0.25f * hp) : c(0xffffff, 0.06f));
        if (click != null) {
            Rectangle2D r = new Rectangle2D.Double(x, y, w, h).createIntersection(view);
            if (r.getHeight() > 0) u.hit(click, r.getX(), r.getY(), r.getWidth(), r.getHeight(), 11);
        }
        // was der Villager will (rechtsbündig in zwei Plätzen), Pfeil, was er gibt
        double sy = y + (h - SLOT) / 2, wx = x + 8 + (2 - t.wants().size()) * (SLOT + 4);
        for (Stack s : t.wants()) {
            slot(u, s, wx, sy, view, click == null);
            wx += SLOT + 4;
        }
        double ax = x + 8 + 2 * (SLOT + 4);
        u.drawIcon("arrow-right", ax + 3, y + h / 2 - 8, 16, c(DIM), 2f);
        double gx = ax + 24;
        slot(u, t.gives(), gx, sy, view, click == null);
        double tx = gx + SLOT + 12, tw = x + w - 12 - tx;
        Font nf = Fonts.inter(Fonts.SEMIBOLD, 14), mf = Fonts.inter(Fonts.REGULAR, 12);
        // verkauft man dem Villager etwas, ist das gewollte Item das Interessante („Paper“ statt „Emerald“)
        boolean buys = t.gives().item().equals("minecraft:emerald");
        String name = Trades.itemName(buys ? t.wants().get(0).item() : t.gives().item());
        String meta = t.only() != null ? "only " + t.only() + " villages"
                : t.bookList() ? "random enchantment \u00b7 click for all books"
                : t.note() != null ? t.note() : (buys ? "you sell" : "you buy") + (t.xp() > 1 ? " · +" + t.xp() + " XP" : "");
        // wie oft, bevor es aufgefüllt werden muss: rechts in der Namenszeile
        String uses = t.maxUses() + "×";
        double uw = u.width(uses, mf) + 8;
        u.textRight(uses, x + w - 12, y + 13, mf, c(DIM));
        u.text(u.fit(name, nf, tw - uw), tx, y + 11, nf, c(TEXT_BRIGHT));
        u.text(u.fit(meta, mf, tw), tx, y + 32, mf, c(t.special() ? 0xd8b4fe : MUTED));
    }

    private static void slot(Ui u, Stack s, double x, double y, Rectangle2D view, boolean link) {
        u.rr(x, y, SLOT, SLOT, 8, c(0x000000, 0.35f));
        u.strokeRr(x, y, SLOT, SLOT, 8, c(0xffffff, 0.10f));
        String cnt = s.count() == 0 ? "?" : s.count() > 1 ? Integer.toString(s.count()) : null;
        u.f.item(s.item(), x + 7, y + 7, SLOT - 14, view, cnt);
        Rectangle2D r = new Rectangle2D.Double(x, y, SLOT, SLOT).createIntersection(view);
        if (link && r.getWidth() > 0 && r.getHeight() > 0) u.hit("go:item:" + s.item(), r.getX(), r.getY(), r.getWidth(), r.getHeight(), 8);
    }

    // ---------- rechts: Suche, wie es funktioniert, Tipp

    private static void side(Ui u, MeepediaView.Model m, Trades t, double x, double y, double w, double h) {
        u.textField("f:filter", x, y, w, 40, m.filter, Fonts.inter(Fonts.MEDIUM, 13f), null, 0, 36);
        u.drawIcon("search", x + 12, y + 12, 16, c(MUTED), 2f);
        String q = m.filter == null ? "" : m.filter.text.trim().toLowerCase(Locale.ROOT);
        double cy = y + 54;
        if (!q.isEmpty()) {
            results(u, m, t.sellers(q), x, cy, w, y + h - cy);
            return;
        }
        Prof p = t.profs.get(m.trades.sel);
        boolean wandering = p != null && p.path().equals("wandering_trader");
        Font tf = Fonts.inter(Fonts.REGULAR, 12.5f);
        // wie es funktioniert
        String p1 = wandering ? "He picks a few offers from each list when he spawns and doesn't level up. He leaves after a while, so trade while he's here."
                : "Each level unlocks a few random offers from its list \u2013 how many stands next to the level.";
        String p2 = "Every trade gives the villager XP (+XP). Used-up offers refill after it works at its workstation.";
        double ch = wandering ? 36 + ArticleViewBridge.height(u, p1, w - 32, tf) + 12
                : 36 + ArticleViewBridge.height(u, p1, w - 32, tf) + 6 + 5 * 21 + 6 + ArticleViewBridge.height(u, p2, w - 32, tf) + 12;
        u.rr(x, cy, w, ch, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, cy, w, ch, 16, c(0xffffff, 0.08f));
        u.text("HOW IT WORKS", x + 16, cy + 14, Fonts.inter(Fonts.SEMIBOLD, 11), c(DIM));
        double ty = cy + 36;
        if (wandering) {
            ty = ArticleViewBridge.para(u, p1, x + 16, ty, w - 32, tf);
        } else {
            ty = ArticleViewBridge.para(u, p1, x + 16, ty, w - 32, tf) + 6;
            for (int i = 0; i < 5; i++) {
                String[] lv = LEVELS[i];
                u.text(lv[1], x + 16, ty, tf, c(Integer.parseInt(lv[2], 16)));
                u.textRight(lv[3], x + w - 16, ty, tf, c(SOFT));
                ty += 21;
            }
            ty = ArticleViewBridge.para(u, p2, x + 16, ty + 6, w - 32, tf);
        }
        cy += ch + 12;
        // Tipp
        String ws = p == null ? null : WORKSTATION.get(p.path());
        String tip = wandering ? "Lead his llamas away with a lead to get two free llamas."
                : ws != null ? "Bad offers? Break the " + Trades.itemName(ws).toLowerCase(Locale.ROOT) + " before the first trade and place it again – the offers roll new."
                : "Cure a zombie villager to get much cheaper offers from it.";
        double th = 40 + ArticleViewBridge.height(u, tip, w - 32, tf);
        u.rr(x, cy, w, th, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, cy, w, th, 16, c(0xc4b5fd, 0.28f));
        u.text("TIP", x + 16, cy + 14, Fonts.inter(Fonts.SEMIBOLD, 11), c(0xc4b5fd));
        ArticleViewBridge.para(u, tip, x + 16, cy + 34, w - 32, tf);
    }

    private static void results(Ui u, MeepediaView.Model m, List<Trades.Seller> list, double x, double y, double w, double h) {
        Theme.Accent a = Theme.accent();
        double ch = Math.min(h, 40 + Math.max(1, list.size()) * 44);
        u.rr(x, y, w, ch, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, y, w, ch, 16, c(0xffffff, 0.08f));
        u.text(list.isEmpty() ? "NOBODY SELLS THAT" : "WHO SELLS IT", x + 16, y + 14, Fonts.inter(Fonts.SEMIBOLD, 11), c(DIM));
        double ry = y + 34;
        Font nf = Fonts.inter(Fonts.SEMIBOLD, 12.5f), sf = Fonts.inter(Fonts.REGULAR, 11);
        Set<String> seen = new LinkedHashSet<>();
        for (Trades.Seller s : list) {
            if (ry + 44 > y + ch) break;
            String key = s.prof().id + s.level().key() + s.trade().gives().item();
            if (!seen.add(key)) continue;
            String id = "trade:sel:" + s.prof().id;
            float hp = u.hp(id);
            if (hp > 0) u.rr(x + 6, ry, w - 12, 40, 10, c(a.c1(), 0.12f * hp));
            u.f.item(s.trade().gives().item(), x + 14, ry + 10, 20, null);
            u.text(u.fit(Trades.itemName(s.trade().gives().item()), nf, w - 60), x + 44, ry + 4, nf, c(TEXT_BRIGHT));
            u.text(u.fit(name(s.prof()) + " · " + levelInfo(s.level().key())[1], sf, w - 60), x + 44, ry + 22, sf, c(MUTED));
            u.hit(id, x + 6, ry, w - 12, 40, 10);
            ry += 44;
        }
    }

    // ------------------------------------------------------------------ Mausrad, Klicks

    public static boolean scroll(MeepediaView.Model m, double vx, double vy, double amount) {
        State st = m.trades;
        if (st.books != null) {
            st.bookTarget = Math.max(0, Math.min(st.bookMax, st.bookTarget - amount * 66));
            return true;
        }
        if (st.listRight < 0) return false;
        if (vx < st.listRight) m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll - amount * 60));
        else if (vx < st.midRight) st.pageScroll = Math.max(0, Math.min(st.pageMax, st.pageScroll - amount * 70));
        return true;
    }

    /** Bücherliste gleitet noch zum Ziel */
    public static boolean animating(State s) {
        return s.books != null && Math.abs(s.bookTarget - s.bookScroll) > 0.5;
    }

    public static boolean action(MeepediaView.Model m, String id) {
        if (id.startsWith("trade:books:close")) {
            m.trades.books = null;
            return true;
        }
        if (id.startsWith("trade:books:")) {
            Prof p = m.index.trades.profs.get(m.trades.sel);
            if (p != null)
                for (Level l : p.levels)
                    for (Trade t : l.trades())
                        if (t.id().toString().equals(id.substring(12))) {
                            m.trades.books = t;
                            m.trades.bookScroll = m.trades.bookTarget = 0;
                        }
            return true;
        }
        if (!id.startsWith("trade:sel:")) return false;
        String p = id.substring(10);
        if (!p.equals(m.trades.sel)) {
            m.trades.sel = p;
            m.trades.pageScroll = 0;
        }
        return true;
    }

    // ------------------------------------------------------------------ Texte

    static String[] levelInfo(String key) {
        for (String[] l : LEVELS) if (l[0].equals(key)) return l;
        return new String[]{key, Names.pretty(key), "8b949e", ""};
    }

    public static String name(Prof p) {
        String ns = p.id.contains(":") ? p.id.substring(0, p.id.indexOf(':')) : "minecraft";
        String key = p.path().equals("wandering_trader") ? "entity." + ns + ".wandering_trader" : "entity." + ns + ".villager." + p.path();
        try {
            String s = Component.translatable(key).getString();
            if (!s.equals(key) && !s.isBlank()) return s;
        } catch (Throwable ignored) {
        }
        return Names.pretty(p.path());
    }

    static String icon(Prof p) {
        String ws = WORKSTATION.get(p.path());
        if (ws != null) return ws;
        if (p.path().equals("wandering_trader")) return "minecraft:wandering_trader_spawn_egg";
        return "minecraft:villager_spawn_egg";
    }

    static String station(Prof p) {
        String ws = WORKSTATION.get(p.path());
        return ws != null ? Trades.itemName(ws) : p.path().equals("wandering_trader") ? "no workstation" : "";
    }

    /** „Sells enchanted books, bookshelves and glass“ – aus den eigenen Angeboten */
    private static final Map<Prof, String> SUMMARY = new java.util.IdentityHashMap<>();

    static String summary(Prof p) {
        return SUMMARY.computeIfAbsent(p, TradesView::summaryOf);
    }

    private static String summaryOf(Prof p) {
        Set<String> sells = new LinkedHashSet<>(), buys = new LinkedHashSet<>();
        for (Level l : p.levels)
            for (Trade t : l.trades()) {
                boolean selling = !t.gives().item().equals("minecraft:emerald");
                String n = Trades.itemName(selling ? t.gives().item() : t.wants().get(0).item());
                (selling ? sells : buys).add(n);
            }
        if (!sells.isEmpty()) return "Sells " + join(sells, 3) + ".";
        return buys.isEmpty() ? "" : "Buys " + join(buys, 3) + ".";
    }

    private static String join(Set<String> set, int max) {
        List<String> l = new ArrayList<>();
        for (String s : set) {
            if (l.size() == max) break;
            l.add(s.toLowerCase(Locale.ROOT));
        }
        if (set.size() > max) return String.join(", ", l) + " and more";
        return l.size() == 1 ? l.get(0) : String.join(", ", l.subList(0, l.size() - 1)) + " and " + l.get(l.size() - 1);
    }

    /** kleiner Absatz mit Umbruch */
    static final class ArticleViewBridge {
        static double para(Ui u, String text, double x, double y, double w, Font f) {
            int[] starts = u.wrapStarts(text, f, w);
            for (int i = 0; i < starts.length; i++) {
                int end = i + 1 < starts.length ? starts[i + 1] : text.length();
                u.text(text.substring(starts[i], end).trim(), x, y, f, c(SOFT));
                y += 19;
            }
            return y;
        }

        static double height(Ui u, String text, double w, Font f) {
            return u.wrapStarts(text, f, w).length * 19;
        }
    }
}
