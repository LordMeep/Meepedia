package de.lordmeep.meepedia;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.Font;
import java.util.List;

import de.lordmeep.meep.ui.AdvancedView;
import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.TextField;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.page.SoundInfo;

/** Startseite von Meepedia: Suche, Bereiche als Kacheln, links die Bereichsleiste. */
public final class MeepediaView {
    private MeepediaView() {}

    /** id, Name, Icon, kurze Beschreibung, Farbe des Icons */
    public static final String[][] SECTIONS = {
            {"items", "Items & blocks", "box", "Recipes, uses, where to find", "67e8f9"},
            {"mobs", "Mobs", "skull", "Health, drops, where they spawn", "86efac"},
            {"biomes", "Biomes", "tree", "Climate, mobs, structures", "a7f3d0"},
            {"structures", "Structures", "home", "Villages, temples, ruins, loot", "fca5a5"},
            {"features", "World features", "layers", "Ores, geodes, trees, wells", "93c5fd"},
            {"enchantments", "Enchantments", "star", "What they do, where they fit, prices", "c4b5fd"},
            {"trades", "Villager trades", "people", "Every profession and workstation", "fdba74"},
            {"brewing", "Brewing", "flask", "Every potion, step by step", "f9a8d4"},
            {"ores", "Ores", "pickaxe", "Best height for every ore", "fcd34d"},
            {"commands", "Commands", "code", "Syntax with examples", "93c5fd"},
            {"tools", "Tools", "sliders", "Anvil planner, calculators", "bef264"},
    };

    /** Meepedia nutzt fast die ganze Breite: Spalten nah am Rand, viel Platz in der Mitte */
    public static final double PAGE_W = 1680, PAGE_MARGIN = 28;
    /** Höhe einer Zeile in den Listen (Strukturen, World features, Biome) */
    public static final double LIST_ROW_H = 58;

    public static final class Model {
        public String crumb = "Main menu";
        public String section = "home";
        public TextField search;
        /** Zustand des Datenverzeichnisses für die Fußzeile. */
        public String status = "";
        public boolean ready;
        /** offene Seite (null = Startseite/Bereich) */
        public de.lordmeep.meepedia.page.Page page;
        public de.lordmeep.meepedia.page.ArticleView.State article;
        public de.lordmeep.meepedia.data.MeepediaIndex index;
        /** Filter- und Scroll-Zustand der Listen (z. B. Strukturen) */
        public TextField filter;
        public double listScroll, listMax;
        /** Suche: Treffer beim Tippen, Auswahl mit den Pfeiltasten */
        public List<de.lordmeep.meepedia.data.MeepediaSearch.Hit> hits = List.of();
        public final CommandsView.State cmds = new CommandsView.State();
        public int sel;
        /** Ergebnisliste der Suche: erste sichtbare Zeile, Fläche der Liste (für das Mausrad) */
        public double hitScroll; // in Pixeln (weich)
        public double[] hitsBox;
        public Object hitsFor;
        public boolean searchOpen;
        /** Items-Liste: hinspringen und kurz aufleuchten */
        public String jumpKey, flashKey;
        public String jumpGroup;
        public long flashAt;
        public double listGoal = Double.NaN;
        /** Auswahl für eine wechselnde Zutat (Rechtsklick), sonst null */
        public de.lordmeep.meepedia.page.ArticleView.Alt altPopup;
        /** wo das Suchfeld gerade steht: x, y, w, h */
        public double[] searchBox;
        /** Erz-Höhen */
        public final OresView.State ores = new OresView.State();
        /** Verzauberungen */
        public final EnchantsView.State enchants = new EnchantsView.State();
        /** Biome */
        public final BiomesView.State biomes = new BiomesView.State();
        /** Villager-Handel */
        public final TradesView.State trades = new TradesView.State();
        /** Brauen */
        public final BrewView.State brew = new BrewView.State();
        /** Bereichsleiste auf breiten Seiten (Erze): 0 = nur Icons, 1 = aufgeklappt; die rechte Spalte macht das Gegenteil */
        public float railP = 1f;
        /** rechte Kante der Leiste und Oberkante (virtuell), damit der Screen weiß, ob die Maus darauf ist */
        public double railRight = -1, railTop;
    }

    public static String[] section(String id) {
        for (String[] s : SECTIONS) if (s[0].equals(id)) return s;
        return null;
    }

    public static void draw(Ui u, Model m) {
        m.searchBox = null;
        drawBody(u, m);
        miniPlayer(u, m);
        if (m.altPopup != null) altPopup(u, m);
        m.hitsBox = null;
        if (m.searchOpen && m.searchBox != null) results(u, m);
    }

    private static void drawBody(Ui u, Model m) {
        if (m.page != null && m.index != null) {
            double[] p = AdvancedView.page(u, "Meepedia", m.page.category, null, PAGE_W, PAGE_MARGIN);
            double x = p[0], w = p[1], top = p[2];
            searchField(u, m, x + w - 320, 34, 320);
            // Leiste: zu (nur Icons), beim Darüberfahren auf – dann klappt rechts die Spalte zu
            float rp = smooth(m.railP);
            double rw = 48 + (206 - 48) * rp;
            m.railRight = x + rw;
            m.railTop = top;
            de.lordmeep.meepedia.page.ArticleView.asideP = 1f - rp;
            double y = top;
            float keep = Ui.labelAlpha;
            Ui.labelAlpha = rp;
            try {
                u.navItem("sec:home", x, y, rw, 42, "home", "Home", false, null, false);
                y += 48;
                for (String[] s : SECTIONS) {
                    boolean on = m.page.key.startsWith("item:") ? s[0].equals("items") : m.page.key.startsWith("structure:") ? s[0].equals("structures")
                            : m.page.key.startsWith("mob:") ? s[0].equals("mobs") : m.page.key.startsWith("feature:") ? s[0].equals("features") : m.page.key.startsWith("biome:") ? s[0].equals("biomes") : m.page.key.startsWith("enchant:") && s[0].equals("enchantments");
                    u.navItem("sec:" + s[0], x, y, rw, 42, s[2], s[1], on, null, false);
                    y += 46;
                }
            } finally {
                Ui.labelAlpha = keep;
            }
            de.lordmeep.meepedia.page.ArticleView.draw(u, m.index, m.page, m.article, x + rw + 24, w - rw - 24, top);
            return;
        }
        // auf einer Befehlsseite wie auf Artikelseiten: „Meepedia / Commands“
        boolean cmdPage = m.section.equals("commands") && m.cmds.cmd != null && m.index != null;
        double[] p = cmdPage ? AdvancedView.page(u, "Meepedia", "Commands", null, PAGE_W, PAGE_MARGIN)
                : AdvancedView.page(u, m.crumb, "Meepedia", "The Minecraft wiki, inside Minecraft", PAGE_W, PAGE_MARGIN);
        double x = p[0], w = p[1], top = p[2];
        double vh = u.f.vh;
        m.railRight = -1;
        m.brew.listRight = -1;
        m.trades.listRight = -1;
        if ((m.section.equals("ores") || m.section.equals("trades") || m.section.equals("brewing") || m.section.equals("commands") && m.cmds.cmd != null) && m.index != null) {
            // breite Seite: schmale Icon-Leiste; bei den Erzen klappt sie beim Darüberfahren auf (rechts klappt dafür zu)
            boolean ores = m.section.equals("ores");
            float rp = smooth(m.railP);
            double rw = 48 + (206 - 48) * rp;
            float keep = Ui.labelAlpha;
            Ui.labelAlpha = rp;
            double ny = top;
            try {
                u.navItem("sec:home", x, ny, rw, 42, "home", "Home", false, null, false);
                ny += 48;
                for (String[] s : SECTIONS) {
                    u.navItem("sec:" + s[0], x, ny, rw, 42, s[2], s[1], s[0].equals(m.section), null, false);
                    ny += 46;
                }
            } finally {
                Ui.labelAlpha = keep;
            }
            m.railRight = x + rw;
            m.railTop = top;
            if (ores) OresView.draw(u, m, x + rw + 24, top, w - rw - 24, vh);
            else if (m.section.equals("brewing")) BrewView.draw(u, m, x + rw + 24, top, w - rw - 24, vh);
            else if (m.section.equals("trades")) {
                TradesView.asideP = 1f - rp;
                TradesView.draw(u, m, x + rw + 24, top, w - rw - 24, vh);
            } else {
                CommandsView.asideP = 1f - rp;
                CommandsView.page(u, m, x + rw + 24, top, w - rw - 24, vh);
            }
            return;
        }

        // ---------- Bereichsleiste (gleitet wieder auf, wenn man von einer Seite mit zugeklappter Leiste kommt)
        float np = smooth(m.railP);
        double nw = 48 + (206 - 48) * np, y = top;
        float keepA = Ui.labelAlpha;
        Ui.labelAlpha = np;
        try {
            u.navItem("sec:home", x, y, nw, 42, "home", "Home", m.section.equals("home"), null, false);
            y += 48;
            for (String[] s : SECTIONS) {
                u.navItem("sec:" + s[0], x, y, nw, 42, s[2], s[1], m.section.equals(s[0]), null, false);
                y += 46;
            }
        } finally {
            Ui.labelAlpha = keepA;
        }

        double cx = x + nw + 24, cw = w - nw - 24;
        if (m.section.equals("home")) home(u, m, cx, top, cw, vh);
        else if (m.section.equals("structures") && m.index != null) structures(u, m, cx, top, cw);
        else if (m.section.equals("features") && m.index != null) features(u, m, cx, top, cw);
        else if (m.section.equals("items") && m.index != null) items(u, m, cx, top, cw);
        else if (m.section.equals("mobs") && m.index != null) mobs(u, m, cx, top, cw);
        else if (m.section.equals("commands") && m.index != null) CommandsView.overview(u, m, cx, top, cw, vh);
        else if (m.section.equals("biomes") && m.index != null) BiomesView.draw(u, m, cx, top, cw, vh);
        else if (m.section.equals("enchantments") && m.index != null) EnchantsView.draw(u, m, cx, top, cw, vh);
        else soon(u, section(m.section), cx, top, cw);
    }

    /** weich ein- und auslaufen */
    static float smooth(float t) {
        t = Math.max(0, Math.min(1, t));
        return t * t * (3 - 2 * t);
    }

    private static void searchField(Ui u, Model m, double x, double y, double w) {
        m.searchBox = new double[]{x, y, w, 40};
        u.textField("f:search", x, y, w, 40, m.search, Fonts.inter(Fonts.MEDIUM, 13.5f), null, 0, 38);
        u.drawIcon("search", x + 13, y + 12, 16, c(MUTED), 2f);
    }

    // ---------- kleiner Player, wenn die Platte auf einer anderen Seite weiterläuft

    private static void miniPlayer(Ui u, Model m) {
        var sg = SoundPlayer.song();
        if (sg == null) return;
        if (m.page != null && m.page.key.equals("item:" + sg.itemId())) return;
        Theme.Accent a = Theme.accent();
        // oben in der Kopfzeile: links neben dem Suchfeld, auf der Startseite oben rechts
        double w = 290, h = 48;
        double x, y;
        if (m.page != null && m.searchBox != null) {
            x = m.searchBox[0] - 12 - w;
            y = m.searchBox[1] + m.searchBox[3] / 2 - h / 2;
        } else {
            double pw = Math.min(PAGE_W, u.f.vw - 2 * PAGE_MARGIN);
            x = (u.f.vw - pw) / 2 + pw - w;
            y = 26;
        }
        for (int i = 0; i < 3; i++) u.rr(x, y, w, h, 14, c(0x0f141b, 0.95f));
        u.strokeRr(x, y, w, h, 14, c(0xffffff, 0.10f));
        u.hit("passive:mini", x, y, w, h, 14);
        de.lordmeep.meepedia.page.ArticleView.vinyl(u, x + 8, y + 7, 34, SoundPlayer.elapsed() * 2.2, SoundPlayer.playing());
        String open = "go:item:" + sg.itemId();
        float ho = u.hp(open);
        Font tf = Fonts.inter(Fonts.SEMIBOLD, 13);
        u.text(u.fit(sg.title(), tf, w - 140), x + 52, y + 7, tf, c(ho > 0 ? 0xbae6fd : TEXT_BRIGHT));
        u.text(SoundInfo.time(SoundPlayer.elapsed()) + " / " + SoundInfo.time(sg.seconds()), x + 52, y + 26, Fonts.inter(Fonts.MEDIUM, 11.5f), c(MUTED));
        u.hit(open, x + 48, y + 4, w - 130, h - 8, 8);
        double frac = sg.seconds() > 0 ? SoundPlayer.elapsed() / sg.seconds() : 0;
        u.rr(x + 14, y + h - 3, (w - 28) * Math.min(1, frac), 2, 1, c(lighten(a.c1())));
        double bx = x + w - 76;
        float ht = u.hp("song:mini:toggle");
        u.rr(bx, y + 9, 30, 30, 15, c(Ui.mix(a.c1(), 0xffffff, 0.15f * ht)));
        de.lordmeep.meepedia.page.ArticleView.glyph(u, SoundPlayer.isPaused() ? "play" : "pause", bx + 6, y + 15, 18, 0xffffff);
        u.hit("song:mini:toggle", bx, y + 9, 30, 30, 15);
        float hs = u.hp("song:mini:stop");
        u.rr(bx + 36, y + 9, 30, 30, 15, c(0xffffff, 0.06f + 0.08f * hs));
        de.lordmeep.meepedia.page.ArticleView.glyph(u, "stop", bx + 43, y + 16, 16, hs > 0 ? TEXT_BRIGHT : SOFT);
        u.hit("song:mini:stop", bx + 36, y + 9, 30, 30, 15);
    }

    // ---------- Auswahl aller Items für eine wechselnde Zutat

    private static void altPopup(Ui u, Model m) {
        var a = m.altPopup;
        Theme.Accent ac = Theme.accent();
        int n = a.items().size();
        int cols = Math.min(8, n);
        int rows = (int) Math.ceil(n / (double) cols);
        double cell = 40, pad = 10, head = 30;
        double w = pad * 2 + cols * cell, h = head + rows * cell + pad + 26;
        double x = Math.min(u.f.vw - w - 12, Math.max(12, a.x() + a.size() / 2 - w / 2));
        double y = a.y() + a.size() + 8;
        if (y + h > u.f.vh - 12) y = a.y() - h - 8;
        for (int i = 3; i >= 1; i--) u.rr(x - i * 2, y - i + 4, w + i * 4, h + i * 3, 16 + i * 2, c(0x000000, 0.10f));
        for (int i = 0; i < 3; i++) u.rr(x, y, w, h, 14, c(0x0f141b, 0.96f));
        u.strokeRr(x, y, w, h, 14, c(0xffffff, 0.10f));
        u.hit("passive:altpop", x, y, w, h, 14);
        // Item-Icons der Seite darunter (die das Spiel obendrauf malt) unter der Auswahl weglassen
        java.awt.geom.Rectangle2D under = new java.awt.geom.Rectangle2D.Double(x, y, w, h);
        u.f.items.removeIf(ic -> under.intersects(ic.x(), ic.y(), ic.size(), ic.size()));
        u.text(n + " items fit here", x + pad + 2, y + 9, Fonts.inter(Fonts.SEMIBOLD, 12.5f), c(MUTED));
        String hovered = null;
        java.awt.geom.Rectangle2D clip = new java.awt.geom.Rectangle2D.Double(x, y, w, h);
        for (int i = 0; i < n; i++) {
            String id = a.items().get(i);
            double cx = x + pad + (i % cols) * cell, cy = y + head + (i / cols) * cell;
            String hid = "go:item:" + id;
            float hp = u.hp(hid);
            if (hp > 0) hovered = id;
            boolean shown = id.equals(a.shown());
            u.rr(cx + 2, cy + 2, cell - 4, cell - 4, 9, shown ? c(ac.c1(), 0.18f + 0.12f * hp) : c(0xffffff, 0.04f + 0.08f * hp));
            if (shown || hp > 0) u.strokeRr(cx + 2, cy + 2, cell - 4, cell - 4, 9, c(lighten(ac.c1()), shown ? 0.5f : 0.4f * hp));
            u.f.item(id, cx + 6, cy + 6, cell - 12, clip);
            u.hit(hid, cx + 2, cy + 2, cell - 4, cell - 4, 9);
        }
        String label = hovered != null ? de.lordmeep.meepedia.data.Names.item(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(hovered)))
                : "Click one to open its page";
        u.text(u.fit(label, Fonts.inter(Fonts.MEDIUM, 12.5f), w - pad * 2), x + pad + 2, y + h - 22, Fonts.inter(Fonts.MEDIUM, 12.5f), c(hovered != null ? TEXT_BRIGHT : DIM));
    }

    // ---------- Ergebnisliste unter dem Suchfeld

    private static final java.util.Map<String, Integer> KIND_COLOR = java.util.Map.of(
            "Block", 0x67e8f9, "Item", 0xa5b4fc, "Structure", 0xfca5a5, "Feature", 0x93c5fd, "Mob", 0x86efac, "Page", 0xfcd34d, "Command", 0x93c5fd, "Biome", 0xa7f3d0, "Enchantment", 0xc4b5fd);

    /** so viele Treffer sind auf einmal zu sehen; der Rest per Mausrad */
    public static final int RESULT_ROWS = 8;
    public static final double RESULT_ROW_H = 48;

    private static void results(Ui u, Model m) {
        double[] b = m.searchBox;
        double w = Math.max(b[2], 440), x = b[0] + b[2] - w, y = b[1] + b[3] + 6;
        if (x < 8) x = 8;
        double rh = 48, pad = 6;
        int total = m.hits.size(), vis = Math.min(total, RESULT_ROWS);
        m.hitScroll = Math.max(0, Math.min(m.hitScroll, (total - vis) * RESULT_ROW_H));
        int n = vis;
        double h = total == 0 ? 64 : pad * 2 + n * rh + 30;
        m.hitsBox = new double[]{x, y, w, h};
        Theme.Accent a = Theme.accent();
        // Schatten + Fläche
        for (int i = 3; i >= 1; i--) u.rr(x - i * 2, y - i + 4, w + i * 4, h + i * 3, 16 + i * 2, c(0x000000, 0.10f));
        // mehrfach füllen: die Deckkraft-Einstellung von MeepOS macht Flächen sonst durchscheinend
        for (int i = 0; i < 4; i++) u.rr(x, y, w, h, 14, c(0x0f141b, 0.97f));
        // Item-Icons der Seite darunter (die das Spiel später obendrauf malt) unter der Liste weglassen
        java.awt.geom.Rectangle2D panel = new java.awt.geom.Rectangle2D.Double(x, y, w, h);
        u.f.items.removeIf(ic -> panel.intersects(ic.x(), ic.y(), ic.size(), ic.size()));
        u.strokeRr(x, y, w, h, 14, c(0xffffff, 0.10f));
        u.hit("passive:sr:panel", x, y, w, h, 14);
        if (total == 0) {
            String q = m.search.text.trim();
            u.textMid(m.ready ? "No page for \u201c" + u.fit(q, Fonts.inter(Fonts.SEMIBOLD, 13.5f), w - 180) + "\u201d yet" : "Meepedia is still reading your game\u2026",
                    x + 18, y + h / 2, Fonts.inter(Fonts.MEDIUM, 13.5f), c(MUTED));
            return;
        }
        String q = m.search.text.trim().toLowerCase(java.util.Locale.ROOT);
        // weich scrollende Liste: erste (teilweise) sichtbare Zeile, alles auf den Listenbereich begrenzt
        double hs = CommandsView.snap(u, m.hitScroll);
        int first = (int) Math.floor(hs / rh);
        double ry = y + pad - (hs - first * rh);
        double listTop = y + pad, listBot = y + pad + n * rh;
        java.awt.geom.Rectangle2D listClip = new java.awt.geom.Rectangle2D.Double(x, listTop, w, listBot - listTop);
        java.awt.Shape keepClip = u.g.getClip();
        u.g.clip(listClip);
        for (int i = first; i < Math.min(total, first + n + 1); i++) {
            var hit = m.hits.get(i);
            String id = "sr:" + i;
            float hp = u.hp(id);
            boolean on = i == m.sel;
            if (on || hp > 0) {
                u.rr(x + 6, ry, w - 12, rh - 2, 10, on ? c(a.c1(), 0.16f + 0.06f * hp) : c(0xffffff, 0.05f * hp));
                if (on) u.rr(x + 6, ry + 10, 3, rh - 22, 2, c(lighten(a.c1())));
            }
            // Icon
            double ix = x + 18, iy = ry + (rh - 2) / 2 - 14;
            if (hit.itemId() != null) u.f.item(hit.itemId(), ix, iy, 28, listClip);
            else {
                int col = KIND_COLOR.getOrDefault(hit.kind(), 0xffffff);
                u.rr(ix, iy, 28, 28, 8, c(col, 0.14f));
                u.drawIcon(hit.icon(), ix + 6, iy + 6, 16, c(col), 2f);
            }
            // Titel mit hervorgehobenem Treffer
            double tx = ix + 42;
            Font tf = Fonts.inter(Fonts.SEMIBOLD, 14.5f), mf = Fonts.inter(Fonts.BOLD, 14.5f);
            String title = u.fit(hit.title(), tf, w - 190);
            int at = title.toLowerCase(java.util.Locale.ROOT).indexOf(q);
            if (at >= 0 && !q.isEmpty() && at + q.length() <= title.length()) {
                double cx2 = tx;
                cx2 += u.text(title.substring(0, at), cx2, ry + 7, tf, c(TEXT_BRIGHT));
                cx2 += u.text(title.substring(at, at + q.length()), cx2, ry + 7, mf, c(lighten(a.c1())));
                u.text(title.substring(at + q.length()), cx2, ry + 7, tf, c(TEXT_BRIGHT));
            } else u.text(title, tx, ry + 7, tf, c(TEXT_BRIGHT));
            u.text(u.fit(hit.sub(), Fonts.inter(Fonts.REGULAR, 12), w - 190), tx, ry + 27, Fonts.inter(Fonts.REGULAR, 12), c(MUTED));
            // Art rechts
            Font kf = Fonts.inter(Fonts.SEMIBOLD, 11.5f);
            int col = KIND_COLOR.getOrDefault(hit.kind(), 0xffffff);
            double kw = u.width(hit.kind(), kf) + 18, kx = x + w - 16 - kw, ky = ry + (rh - 2) / 2 - 11;
            u.rr(kx, ky, kw, 22, 11, c(col, 0.12f));
            u.textMid(hit.kind(), kx + 9, ky + 11, kf, c(col));
            double h0 = Math.max(ry, listTop), h1 = Math.min(ry + rh - 2, listBot);
            if (h1 > h0) u.hit(id, x + 6, h0, w - 12, h1 - h0, 10);
            ry += rh;
        }
        u.g.setClip(keepClip);
        ry = listBot;
        // Scrollleiste, wenn mehr Treffer da sind, als passen
        if (total > vis) {
            double th = n * rh - 8, ty = y + pad + 4, bar = Math.max(24, th * vis / total);
            double by = ty + (th - bar) * m.hitScroll / Math.max(1, (total - vis) * rh);
            u.rr(x + w - 7, ty, 3, th, 1.5, c(0xffffff, 0.05f));
            u.rr(x + w - 7, by, 3, bar, 1.5, c(0xffffff, 0.28f));
        }
        // Fußzeile
        u.rr(x + 14, ry + 2, w - 28, 1, 0, c(0xffffff, 0.07f));
        Font hf = Fonts.inter(Fonts.MEDIUM, 11.5f);
        u.textMid("\u2191 \u2193  choose    \u21b5  open    Esc  clear", x + 18, ry + 17, hf, c(DIM));
        if (total > vis) u.textRight(total + " results \u00b7 scroll for more", x + w - 18, ry + 10, hf, c(DIM));
    }

    /** Ein paar Seiten zum Ausprobieren, solange die Suche noch einfach ist. */
    public static final String[][] TRY = {{"item:minecraft:coal_block", "Block of Coal"}, {"item:minecraft:diamond_ore", "Diamond Ore"},
            {"structure:trail_ruins", "Trail Ruins"}, {"structure:villages", "Villages"}, {"feature:minecraft:amethyst_geode", "Amethyst Geode"},
            {"mob:minecraft:zombie", "Zombie"}};

    private static void home(Ui u, Model m, double cx, double top, double cw, double vh) {
        Theme.Accent a = Theme.accent();
        // Kopf mit Suche
        double hh = 150;
        u.rr(cx, top, cw, hh, 18, c(0x0d1117, 0.78f));
        u.strokeRr(cx, top, cw, hh, 18, c(0xffffff, 0.08f));
        u.text("Look anything up", cx + 24, top + 20, Fonts.inter(Fonts.SEMIBOLD, 13), c(lighten(a.c1())));
        u.text("What do you want to know?", cx + 24, top + 40, Fonts.display(24), c(TEXT_BRIGHT));
        m.searchBox = new double[]{cx + 24, top + 86, cw - 48, 44};
        u.textField("f:search", cx + 24, top + 86, cw - 48, 44, m.search, Fonts.inter(Fonts.MEDIUM, 14.5f), null, 0, 42);
        u.drawIcon("search", cx + 38, top + 99, 18, c(MUTED), 2f);

        // Kacheln
        int cols = 3;
        double gap = 10, tw = (cw - gap * (cols - 1)) / cols, th = 72, ty = top + hh + 14;
        for (int i = 0; i < SECTIONS.length; i++) {
            String[] s = SECTIONS[i];
            double tx = cx + (i % cols) * (tw + gap), yy = ty + (i / cols) * (th + gap);
            String id = "tile:" + s[0];
            float hp = u.hp(id);
            u.rr(tx, yy, tw, th, 16, c(0xffffff, 0.035f + 0.04f * hp));
            u.strokeRr(tx, yy, tw, th, 16, c(0xffffff, 0.08f + 0.08f * hp));
            int col = Integer.parseInt(s[4], 16);
            u.rr(tx + 14, yy + 18, 36, 36, 11, c(0xffffff, 0.06f));
            u.drawIcon(s[2], tx + 23, yy + 27, 18, c(col), 2f);
            Font nf = Fonts.inter(Fonts.SEMIBOLD, 14.5f);
            u.text(u.fit(s[1], nf, tw - 76), tx + 62, yy + 15, nf, c(TEXT_BRIGHT));
            Font sf = Fonts.inter(Fonts.REGULAR, 12.5f);
            u.text(u.fit(s[3], sf, tw - 76), tx + 62, yy + 37, sf, c(MUTED));
            u.hit(id, tx, yy, tw, th, 16);
        }
        double fy = ty + ((SECTIONS.length + cols - 1) / cols) * (th + gap) + 6;
        if (m.ready && fy + 70 < vh - 20) {
            Font lf = Fonts.inter(Fonts.SEMIBOLD, 12);
            double lx = cx + u.text("TRY", cx, fy + 7, lf, c(MUTED)) + 12;
            for (String[] t : TRY) {
                Font cf = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
                double chw = u.width(t[1], cf) + 44;
                if (lx + chw > cx + cw) break;
                String id = "go:" + t[0];
                float hp = u.hp(id);
                u.rr(lx, fy, chw, 30, 15, c(0xffffff, 0.04f + 0.05f * hp));
                u.strokeRr(lx, fy, chw, 30, 15, c(0xffffff, 0.09f + 0.08f * hp));
                if (t[0].startsWith("item:")) u.f.item(t[0].substring(5), lx + 7, fy + 6, 18, null);
                else if (t[0].startsWith("mob:")) u.f.item(t[0].substring(4) + "_spawn_egg", lx + 7, fy + 6, 18, null);
                else u.drawIcon(t[0].startsWith("structure:") ? "home" : "tree", lx + 8, fy + 7, 16, c(lighten(Theme.accent().c1())), 2f);
                u.textMid(t[1], lx + 32, fy + 15, cf, c(hp > 0 ? TEXT_BRIGHT : SOFT));
                u.hit(id, lx, fy, chw, 30, 15);
                lx += chw + 8;
            }
            fy += 46;
        }
        if (fy + 20 < vh - 20) {
            Theme.Accent ac = Theme.accent();
            u.rr(cx, fy + 4, 8, 8, 4, c(m.ready ? 0x56d364 : 0xe3b341));
            u.text(m.status, cx + 16, fy, Fonts.inter(Fonts.REGULAR, 12.5f), c(m.ready ? MUTED : DIM));
        }
        if (fy + 42 < vh - 12) {
            // Hinweis: alles wird automatisch aus den Spieldateien gebaut
            Font df = Fonts.inter(Fonts.REGULAR, 12f);
            u.text("Pages are built automatically by reading your game's files. Not every fact or sentence has been checked by hand,",
                    cx + 16, fy + 22, df, c(DIM));
            u.text("so if something looks off, the game itself is always right.", cx + 16, fy + 38, df, c(DIM));
        }
    }

    /** Eine Zeile in den Listen (Strukturen, World features, Biome): überall gleich groß und gleich umrandet */
    static void listRow(Ui u, String hid, double x, double y, double w, double h, String icon, int tint, String title, String sub, java.awt.geom.Rectangle2D view) {
        listRow(u, hid, x, y, w, h, icon, null, tint, title, sub, view);
    }

    /** itemIcon != null: statt des Symbols ein echtes Item im Kästchen (z. B. ein verzaubertes Buch) */
    static void listRow(Ui u, String hid, double x, double y, double w, double h, String icon, String itemIcon, int tint, String title, String sub,
                        java.awt.geom.Rectangle2D view) {
        float hp = u.hp(hid);
        u.rr(x, y, w, h, 14, c(0xffffff, 0.03f + 0.04f * hp));
        u.strokeRr(x, y, w, h, 14, c(0xffffff, 0.07f + 0.08f * hp));
        double ib = h - 20;
        u.rr(x + 10, y + 10, ib, ib, 11, c(tint, 0.16f + 0.08f * hp));
        if (itemIcon != null) u.f.item(itemIcon, x + 10 + ib / 2 - 12, y + 10 + ib / 2 - 12, 24, view);
        else u.drawIcon(icon, x + 10 + ib / 2 - 11, y + 10 + ib / 2 - 11, 22, c(lighten(tint)), 1.9f);
        double tx = x + ib + 26;
        u.text(u.fit(title, Fonts.inter(Fonts.SEMIBOLD, 15), w - ib - 90), tx, y + 10, Fonts.inter(Fonts.SEMIBOLD, 15), c(TEXT_BRIGHT));
        u.text(u.fit(sub, Fonts.inter(Fonts.REGULAR, 12.5f), w - ib - 90), tx, y + 33, Fonts.inter(Fonts.REGULAR, 12.5f), c(MUTED));
        u.drawIcon("chevron-right", x + w - 30, y + h / 2 - 9, 18, c(hp > 0 ? TEXT_BRIGHT : DIM), 2.2f);
        java.awt.geom.Rectangle2D r = new java.awt.geom.Rectangle2D.Double(x, y, w, h).createIntersection(view);
        if (r.getHeight() > 0) u.hit(hid, r.getX(), r.getY(), r.getWidth(), r.getHeight(), 14);
    }

    private static void structures(Ui u, Model m, double cx, double top, double cw) {
        double vh = u.f.vh;
        u.text("Structures", cx, top + 4, Fonts.display(24), c(TEXT_BRIGHT));
        // Filter
        double fw = Math.min(300, cw * 0.45);
        u.textField("f:filter", cx + cw - fw, top, fw, 40, m.filter, Fonts.inter(Fonts.MEDIUM, 13.5f), null, 0, 38);
        u.drawIcon("search", cx + cw - fw + 13, top + 12, 16, c(MUTED), 2f);
        String q = m.filter == null ? "" : m.filter.text.trim().toLowerCase(java.util.Locale.ROOT);
        List<de.lordmeep.meepedia.data.MeepediaIndex.Family> list = new java.util.ArrayList<>();
        for (var f : m.index.families.values()) if (q.isEmpty() || f.title.toLowerCase(java.util.Locale.ROOT).contains(q) || f.id.contains(q)) list.add(f);
        double vy = top + 56, viewH = vh - vy - 16, rh = LIST_ROW_H + 8;
        java.awt.geom.Rectangle2D view = new java.awt.geom.Rectangle2D.Double(cx - 4, vy, cw + 8, viewH);
        double contentH = list.size() * rh;
        m.listMax = Math.max(0, contentH - viewH);
        m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll));
        java.awt.Shape keep = u.g.getClip();
        u.g.clip(view);
        double y = vy - CommandsView.snap(u, m.listScroll);
        if (list.isEmpty()) u.text("No structure matches \u201c" + m.filter.text.trim() + "\u201d.", cx, vy + 10, Fonts.inter(Fonts.MEDIUM, 14), c(MUTED));
        for (var f : list) {
            if (y + rh < vy || y > vy + viewH) {
                y += rh;
                continue;
            }
            String id = "go:structure:" + f.id;
            String dim = de.lordmeep.meepedia.page.WorldPages.dimensionOf(m.index, f);
            String sub = dim + " · " + f.biomes.size() + (f.biomes.size() == 1 ? " biome" : " biomes")
                    + (f.loot.isEmpty() ? "" : " · " + f.loot.size() + (f.loot.size() == 1 ? " loot table" : " loot tables"))
                    + (f.structures.size() > 1 ? " · " + f.structures.size() + " variants" : "");
            listRow(u, id, cx, y, cw - 14, LIST_ROW_H, "home", Theme.accent().c1(), f.title, sub, view);
            y += rh;
        }
        u.g.setClip(keep);
        if (m.listMax > 0) u.scrollbar("list", cx + cw - 6, vy, viewH, contentH, m.listScroll, m.listMax, 4, false);
    }

    /** Typ eines Features → Gruppe in der Liste */
    public static String featureGroup(String type) {
        type = type.replace("minecraft:", "");
        if (type.contains("ore") || type.equals("scattered_ore")) return "Ores";
        if (type.contains("tree") || type.contains("patch") || type.contains("vegetation") || type.contains("flower") || type.contains("bamboo")
                || type.contains("mushroom") || type.contains("vine") || type.contains("kelp") || type.contains("seagrass") || type.contains("coral")
                || type.contains("cactus") || type.contains("sugar") || type.contains("selector") || type.contains("sea_pickle")) return "Plants & trees";
        if (type.contains("lake") || type.contains("spring") || type.contains("disk") || type.contains("geode") || type.contains("pillar")
                || type.contains("iceberg") || type.contains("spike") || type.contains("delta") || type.contains("basalt") || type.contains("dripstone")
                || type.contains("boulder") || type.contains("rock") || type.contains("blob") || type.contains("column")) return "Rocks, water & terrain";
        return "Other";
    }

    private static void features(Ui u, Model m, double cx, double top, double cw) {
        double vh = u.f.vh;
        u.text("World features", cx, top + 4, Fonts.display(24), c(TEXT_BRIGHT));
        double fw = Math.min(300, cw * 0.45);
        u.textField("f:filter", cx + cw - fw, top, fw, 40, m.filter, Fonts.inter(Fonts.MEDIUM, 13.5f), null, 0, 38);
        u.drawIcon("search", cx + cw - fw + 13, top + 12, 16, c(MUTED), 2f);
        String q = m.filter == null ? "" : m.filter.text.trim().toLowerCase(java.util.Locale.ROOT);
        // nur Features, die das Spiel selbst in Biome setzt (die übrigen sind Bausteine anderer Features)
        java.util.Map<String, List<net.minecraft.resources.Identifier>> groups = new java.util.LinkedHashMap<>();
        for (String g : new String[]{"Ores", "Rocks, water & terrain", "Plants & trees", "Other"}) groups.put(g, new java.util.ArrayList<>());
        for (var id : m.index.featureBiomes.keySet()) {
            String name = de.lordmeep.meepedia.data.Names.feature(id);
            if (!q.isEmpty() && !name.toLowerCase(java.util.Locale.ROOT).contains(q) && !id.getPath().contains(q)) continue;
            groups.get(featureGroup(m.index.featureType.getOrDefault(id, ""))).add(id);
        }
        for (var l : groups.values()) l.sort(java.util.Comparator.comparing(de.lordmeep.meepedia.data.Names::feature));
        double vy = top + 56, viewH = vh - vy - 16, rh = LIST_ROW_H + 8, gh = 40;
        double contentH = 0;
        for (var e : groups.entrySet()) if (!e.getValue().isEmpty()) contentH += gh + e.getValue().size() * rh;
        java.awt.geom.Rectangle2D view = new java.awt.geom.Rectangle2D.Double(cx - 4, vy, cw + 8, viewH);
        m.listMax = Math.max(0, contentH - viewH);
        m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll));
        java.awt.Shape keep = u.g.getClip();
        u.g.clip(view);
        double y = vy - CommandsView.snap(u, m.listScroll);
        if (contentH == 0) u.text("No world feature matches \u201c" + m.filter.text.trim() + "\u201d.", cx, vy + 10, Fonts.inter(Fonts.MEDIUM, 14), c(MUTED));
        for (var e : groups.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            u.text(e.getKey().toUpperCase(java.util.Locale.ROOT) + "  ·  " + e.getValue().size(), cx + 4, y + 16, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
            y += gh;
            for (var id : e.getValue()) {
                if (y + rh >= vy && y <= vy + viewH) {
                    String hid = "go:feature:" + id;
                    String type = m.index.featureType.getOrDefault(id, "").replace("minecraft:", "");
                    String icon = type.contains("ore") ? "pickaxe" : type.equals("geode") ? "star" : e.getKey().startsWith("Plants") ? "tree" : "layers";
                    int nb = m.index.featureBiomes.getOrDefault(id, java.util.Set.of()).size();
                    int nbl = m.index.featureBlocks.getOrDefault(id, java.util.Set.of()).size();
                    String sub = de.lordmeep.meepedia.data.Names.pretty(type) + " · " + nb + (nb == 1 ? " biome" : " biomes") + (nbl > 0 ? " · " + nbl + (nbl == 1 ? " block" : " blocks") : "");
                    listRow(u, hid, cx, y, cw - 14, LIST_ROW_H, icon, 0x93c5fd, de.lordmeep.meepedia.data.Names.feature(id), sub, view);
                }
                y += rh;
            }
        }
        u.g.setClip(keep);
        if (m.listMax > 0) u.scrollbar("list", cx + cw - 6, vy, viewH, contentH, m.listScroll, m.listMax, 4, false);
    }

    /** Eine Kachel in einer Katalog-Liste: Schlüssel (zum Hinspringen), Icon-Item, Name, Link-Thema */
    public record Entry(String key, String icon, String name, String link) {}

    public record Group(String id, String name, List<Entry> entries) {}

    private static List<Group> itemGroups(Model m) {
        List<Group> out = new java.util.ArrayList<>();
        for (var g : de.lordmeep.meepedia.data.ItemCatalog.groups(m.index)) {
            List<Entry> es = new java.util.ArrayList<>();
            for (var it : g.items()) {
                String id = de.lordmeep.meepedia.data.Names.id(it);
                if (de.lordmeep.meepedia.page.PotionPages.holdsPotions(it)) {
                    // jeder Trank eine eigene Kachel und Seite (wie im Kreativ-Inventar)
                    for (var pid : de.lordmeep.meepedia.page.PotionPages.potions(it)) {
                        var b = new de.lordmeep.meepedia.data.Brewing.Bottle(it, pid);
                        es.add(new Entry(b.icon(), b.icon(), BrewView.pageTitle(b), "item:" + b.icon()));
                    }
                    continue;
                }
                es.add(new Entry(id, id, de.lordmeep.meepedia.data.Names.item(it), "item:" + id));
            }
            out.add(new Group(g.id(), g.name(), es));
        }
        return out;
    }

    private static List<Group> mobGroups;

    private static List<Group> mobGroups() {
        if (mobGroups != null) return mobGroups;
        List<Group> out = new java.util.ArrayList<>();
        for (var g : de.lordmeep.meepedia.data.Mobs.groups()) {
            List<Entry> es = new java.util.ArrayList<>();
            for (var t : g.mobs()) {
                String id = de.lordmeep.meepedia.data.Mobs.id(t);
                var egg = de.lordmeep.meepedia.data.Mobs.egg(t);
                es.add(new Entry(id, egg == null ? null : de.lordmeep.meepedia.data.Names.id(egg), de.lordmeep.meepedia.data.Names.entity(id), "mob:" + id));
            }
            out.add(new Group(g.id(), g.name(), es));
        }
        return mobGroups = out;
    }

    private static void items(Ui u, Model m, double cx, double top, double cw) {
        List<Group> groups = itemGroups(m);
        int total = 0;
        for (var g : groups) total += g.entries().size();
        catalog(u, m, cx, top, cw, "Items & blocks",
                String.format(java.util.Locale.ROOT, "%,d blocks and items, sorted like the Creative inventory. Search to jump to one.", total), groups);
    }

    private static void mobs(Ui u, Model m, double cx, double top, double cw) {
        List<Group> groups = mobGroups();
        int total = 0;
        for (var g : groups) total += g.entries().size();
        catalog(u, m, cx, top, cw, "Mobs", total + " mobs, grouped by how the game spawns them. Search to jump to one.", groups);
    }

    // ---------- Katalog: Kacheln in Gruppen, Hinspringen mit Aufleuchten

    private static final long ITEM_FLASH_MS = 2400;

    public static boolean itemFlashing(Model m) {
        return m.flashKey != null && System.currentTimeMillis() - m.flashAt < ITEM_FLASH_MS;
    }

    private static void catalog(Ui u, Model m, double cx, double top, double cw, String title, String sub, List<Group> groups) {
        double vh = u.f.vh;
        Theme.Accent a = Theme.accent();
        u.text(title, cx, top + 4, Fonts.display(24), c(TEXT_BRIGHT));
        u.text(sub, cx, top + 40, Fonts.inter(Fonts.REGULAR, 13.5f), c(MUTED));
        searchField(u, m, cx, top + 70, Math.min(cw, 520));
        // Gruppen zum Hinspringen
        Font pf = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
        double px = cx, py = top + 124;
        for (var g : groups) {
            double pw = u.width(g.name(), pf) + 24;
            if (px + pw > cx + cw && px > cx) {
                px = cx;
                py += 36;
            }
            String id = "grp:" + g.id();
            float hp = u.hp(id);
            u.rr(px, py, pw, 28, 14, c(0xffffff, 0.04f + 0.06f * hp));
            u.strokeRr(px, py, pw, 28, 14, c(0xffffff, 0.09f + 0.10f * hp));
            u.textMid(g.name(), px + 12, py + 14, pf, c(hp > 0 ? TEXT_BRIGHT : SOFT));
            u.hit(id, px, py, pw, 28, 14);
            px += pw + 8;
        }

        // Raster
        double vy = py + 44, viewH = vh - vy - 16, gw = cw - 14;
        int cols = Math.max(2, (int) (gw / 230));
        double gap = 8, tw = (gw - gap * (cols - 1)) / cols, th = 46, gh = 46;
        double y0 = 0;
        java.util.Map<String, Double> groupY = new java.util.HashMap<>();
        double jumpY = Double.NaN;
        for (var g : groups) {
            groupY.put(g.id(), y0);
            y0 += gh;
            if (m.jumpKey != null) {
                for (int i = 0; i < g.entries().size(); i++)
                    if (g.entries().get(i).key().equals(m.jumpKey)) {
                        jumpY = y0 + (i / cols) * (th + gap);
                        break;
                    }
            }
            y0 += Math.ceil(g.entries().size() / (double) cols) * (th + gap) + 10;
        }
        double contentH = y0;
        m.listMax = Math.max(0, contentH - viewH);
        if (m.jumpKey != null) {
            if (!Double.isNaN(jumpY)) {
                m.listGoal = Math.max(0, Math.min(m.listMax, jumpY - viewH / 2 + th / 2));
                m.flashKey = m.jumpKey;
                m.flashAt = System.currentTimeMillis();
            }
            m.jumpKey = null;
        }
        if (m.jumpGroup != null) {
            Double gy = groupY.get(m.jumpGroup);
            if (gy != null) m.listGoal = Math.max(0, Math.min(m.listMax, gy));
            m.jumpGroup = null;
        }
        if (!Double.isNaN(m.listGoal)) {
            m.listScroll += (m.listGoal - m.listScroll) * 0.28;
            if (Math.abs(m.listGoal - m.listScroll) < 0.5) {
                m.listScroll = m.listGoal;
                m.listGoal = Double.NaN;
            }
        }
        m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll));

        java.awt.geom.Rectangle2D view = new java.awt.geom.Rectangle2D.Double(cx - 6, vy, cw + 12, viewH);
        java.awt.Shape keep = u.g.getClip();
        u.g.clip(view);
        long now = System.currentTimeMillis();
        float flash = 0;
        if (itemFlashing(m)) {
            double t = now - m.flashAt;
            flash = t < 150 ? (float) (t / 150) : t < 900 ? 1f : (float) Math.pow(1 - (t - 900) / (ITEM_FLASH_MS - 900), 2);
        }
        Font nf = Fonts.inter(Fonts.MEDIUM, 13.5f);
        double y = vy - CommandsView.snap(u, m.listScroll);
        for (var g : groups) {
            if (y + gh > vy && y < vy + viewH) {
                u.text(g.name(), cx, y + 14, Fonts.inter(Fonts.BOLD, 15.5f), c(TEXT_BRIGHT));
                double nw = u.width(g.name(), Fonts.inter(Fonts.BOLD, 15.5f));
                u.text(Integer.toString(g.entries().size()), cx + nw + 10, y + 16, Fonts.inter(Fonts.SEMIBOLD, 12.5f), c(DIM));
                u.rr(cx + nw + 40, y + 24, gw - nw - 40, 1, 0, c(0xffffff, 0.07f));
            }
            y += gh;
            int n = g.entries().size();
            double end = y + Math.ceil(n / (double) cols) * (th + gap);
            if (end < vy || y > vy + viewH) {
                y = end + 10;
                continue;
            }
            for (int i = 0; i < n; i++) {
                double tx = cx + (i % cols) * (tw + gap), ty = y + (i / cols) * (th + gap);
                if (ty + th < vy || ty > vy + viewH) continue;
                Entry e = g.entries().get(i);
                String id = "go:" + e.link();
                float hp = u.hp(id);
                float fl = e.key().equals(m.flashKey) ? flash : 0;
                u.rr(tx, ty, tw, th, 12, c(Ui.mix(0xffffff, a.c1(), fl), 0.035f + 0.05f * hp + 0.22f * fl));
                u.strokeRr(tx, ty, tw, th, 12, fl > 0 ? c(lighten(a.c1()), 0.25f + 0.6f * fl) : c(0xffffff, 0.06f + 0.10f * hp));
                if (fl > 0) u.rr(tx, ty + 10, 3, th - 20, 2, c(lighten(a.c1()), fl));
                if (e.icon() != null) u.f.item(e.icon(), tx + 9, ty + 9, 28, view);
                u.text(u.fit(e.name(), nf, tw - 58), tx + 46, ty + 14, nf, c(hp > 0 || fl > 0 ? TEXT_BRIGHT : SOFT));
                java.awt.geom.Rectangle2D r = new java.awt.geom.Rectangle2D.Double(tx, ty, tw, th).createIntersection(view);
                if (r.getHeight() > 0) u.hit(id, r.getX(), r.getY(), r.getWidth(), r.getHeight(), 12);
            }
            y = end + 10;
        }
        u.g.setClip(keep);
        if (m.listMax > 0) u.scrollbar("list", cx + cw - 6, vy, viewH, contentH, m.listScroll, m.listMax, 4, false);
    }

    private static void soon(Ui u, String[] s, double cx, double top, double cw) {
        if (s == null) return;
        Theme.Accent a = Theme.accent();
        double h = 220;
        u.rr(cx, top, cw, h, 18, c(0x0d1117, 0.78f));
        u.strokeRr(cx, top, cw, h, 18, c(0xffffff, 0.08f));
        int col = Integer.parseInt(s[4], 16);
        u.rr(cx + 28, top + 28, 56, 56, 16, c(0xffffff, 0.06f));
        u.drawIcon(s[2], cx + 42, top + 42, 28, c(col), 2f);
        u.text(s[1], cx + 104, top + 32, Fonts.display(24), c(TEXT_BRIGHT));
        u.text(s[3], cx + 104, top + 66, Fonts.inter(Fonts.REGULAR, 14), c(MUTED));
        u.text("This part of Meepedia is being built.", cx + 28, top + 120, Fonts.inter(Fonts.SEMIBOLD, 14.5f), c(SOFT));
        u.text("It will fill itself from your game's own data – no outdated wiki pages.", cx + 28, top + 146,
                Fonts.inter(Fonts.REGULAR, 13.5f), c(MUTED));
        u.button("sec:home", cx + 28, top + h - 56, 150, 38, "Back to Home", Ui.Style.SECONDARY, "arrow-left");
    }
}
