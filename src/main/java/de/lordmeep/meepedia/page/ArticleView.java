package de.lordmeep.meepedia.page;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.Font;
import java.awt.Shape;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.crafting.display.FurnaceRecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapedCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.ShapelessCraftingRecipeDisplay;
import net.minecraft.world.item.crafting.display.SlotDisplay;
import net.minecraft.world.item.crafting.display.SmithingRecipeDisplay;
import net.minecraft.world.item.crafting.display.StonecutterRecipeDisplay;

/** Zeichnet eine Wiki-Seite: Artikel (scrollt) in der Mitte, rechts Infobox und Inhaltsverzeichnis. */
public final class ArticleView {
    private ArticleView() {}

    public static final class State {
        public double scroll, contentH, viewH;
        public int efficiency;
        /** wechselt alle ~1,2 s: welches Item eines Tags gezeigt wird */
        public long cycle;
        public boolean hasCycling;
        public int active;
        /** Kapitel, das nach einem Klick im Inhaltsverzeichnis kurz aufleuchtet */
        public int flash = -1;
        /** aktuelle Seite je Rezept-Block (durchblättern) */
        public final java.util.Map<Page.Recipes, Integer> recipePage = new java.util.IdentityHashMap<>();
        /** Rezept-Blöcke mit Blätter-Knöpfen in diesem Bild (Index = Schlüssel in der Hit-ID) */
        public final java.util.List<Page.Recipes> pagers = new java.util.ArrayList<>();
        /** Felder mit wechselnden Zutaten in diesem Bild */
        public final java.util.List<Alt> alts = new java.util.ArrayList<>();

        public void turn(int key, int dir) {
            if (key < 0 || key >= pagers.size()) return;
            Page.Recipes r = pagers.get(key);
            recipePage.put(r, recipePage.getOrDefault(r, 0) + dir);
        }
        public long flashAt;
        public static final long FLASH_MS = 1700;

        public boolean flashing(long now) {
            return flash >= 0 && now - flashAt < FLASH_MS;
        }

        /** 0..1: kurz einblenden, halten, langsam ausblenden */
        public float flashAlpha(long now) {
            if (!flashing(now)) return 0;
            double t = now - flashAt;
            if (t < 140) return (float) (t / 140);
            if (t < 650) return 1;
            double k = (t - 650) / (FLASH_MS - 650);
            return (float) Math.pow(1 - k, 2);
        }
    }

    private static final int LINK = 0x7dd3fc;
    private static final double LINE = 23;

    /** x, w: Bereich rechts neben der schmalen Leiste. */
    /** Ein Feld mit mehreren möglichen Zutaten: alle Items, das gezeigte, Lage (virtuell) */
    public record Alt(List<String> items, String shown, double x, double y, double size) {}

    public static void draw(Ui u, MeepediaIndex idx, Page p, State st, double x, double w, double top) {
        st.pagers.clear();
        st.alts.clear();
        double vh = u.f.vh;
        float q = 1f - Math.max(0f, Math.min(1f, asideP)); // 0 = volle rechte Spalte, 1 = schmal
        double asideW = 300 - (300 - SLIM_W) * q, gap = 24;
        double ax = x, aw = w - asideW - gap;
        double viewTop = top, viewH = vh - top - 16;
        st.viewH = viewH;
        Rectangle2D view = new Rectangle2D.Double(ax - 6, viewTop, aw + 12, viewH);
        st.hasCycling = false;

        // ---------- Artikel
        Shape keep = u.g.getClip();
        u.g.clip(view);
        // gerundet wie gezeichnet: so bleibt die Seitenlänge von Bild zu Bild gleich (sonst wackelt es am Ende)
        double drawn = de.lordmeep.meepedia.CommandsView.snap(u, st.scroll);
        double y = viewTop - drawn;
        // Schlagwörter
        double cx = ax;
        Font chf = Fonts.inter(Fonts.SEMIBOLD, 12);
        for (String ch : p.chips) {
            double cw = u.width(ch, chf) + 20;
            u.rr(cx, y, cw, 26, 13, c(0xffffff, 0.05f));
            u.strokeRr(cx, y, cw, 26, 13, c(0xffffff, 0.09f));
            u.textMid(ch, cx + 10, y + 13, chf, c(SOFT));
            cx += cw + 8;
        }
        y += 38;
        u.text(p.title, ax, y, Fonts.display(32), c(TEXT_BRIGHT));
        y += 48;
        y = para(u, p.lead, ax, y, Math.min(aw, 640), Fonts.inter(Fonts.REGULAR, 15.5f), TEXT, view, 25) + 4;

        for (int si = 0; si < p.sections.size(); si++) {
            Page.Section s = p.sections.get(si);
            if (s.level == 0) {
                y += 26;
                s.y = y + drawn - viewTop;
                flash(u, st, si, ax, y, aw, 39);
                Font nf = Fonts.inter(Fonts.SEMIBOLD, 14);
                double nw = u.text(s.num, ax, y + 4, nf, c(DIM));
                u.text(s.title, ax + nw + 10, y, Fonts.display(21), c(TEXT_BRIGHT));
                y += 34;
                u.rr(ax, y, aw, 1, 0, c(0xffffff, 0.08f));
                y += 4;
            } else {
                y += 18;
                s.y = y + drawn - viewTop;
                flash(u, st, si, ax, y, aw, 28);
                Font nf = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
                double nw = u.text(s.num, ax, y + 2, nf, c(DIM));
                u.text(s.title, ax + nw + 8, y, Fonts.inter(Fonts.BOLD, 15.5f), c(TEXT_BRIGHT));
                y += 26;
            }
            for (Page.Block b : s.blocks) y = block(u, idx, p, b, ax, y, aw, view, st) + 4;
        }
        y += 40;
        st.contentH = y + drawn - viewTop;
        u.g.setClip(keep);
        double max = Math.max(0, st.contentH - viewH);
        if (max > 0) u.scrollbar("article", ax + aw + 8, viewTop, viewH, st.contentH, st.scroll, max, 4, false);

        // aktives Kapitel: das letzte, dessen Anfang schon oben angekommen ist
        st.active = 0;
        for (int i = 0; i < p.sections.size(); i++) if (p.sections.get(i).y - 30 <= st.scroll) st.active = i;
        if (st.scroll >= max - 2 && max > 0) st.active = p.sections.size() - 1;
        if (st.flashing(System.currentTimeMillis()) && st.flash < p.sections.size()) st.active = st.flash;

        // ---------- rechts
        double sx = x + w - asideW;
        if (q < 0.5f) {
            // rutscht nach rechts hinaus: in voller Breite zeichnen, rechts abschneiden
            Shape k2 = u.g.getClip();
            u.g.clip(new Rectangle2D.Double(sx - 2, 0, asideW + 4, vh));
            int itemsBefore = u.f.items.size();
            aside(u, idx, p, st, sx, top, 300, vh);
            u.g.setClip(k2);
            Rectangle2D keepR = new Rectangle2D.Double(sx - 2, 0, asideW + 4, vh);
            for (int i = u.f.items.size() - 1; i >= itemsBefore; i--) {
                var ic = u.f.items.get(i);
                if (!keepR.contains(ic.x(), ic.y(), ic.size(), ic.size())) u.f.items.remove(i);
            }
        } else asideSlim(u, p, sx, top, asideW, (q - 0.5f) * 2f);
    }

    /** Breite der zugeklappten rechten Spalte */
    public static final double SLIM_W = 84;
    /** 1 = rechte Spalte offen, 0 = zugeklappt (die Bereichsleiste links ist dann offen) */
    public static float asideP = 1f;

    /** zugeklappt: nur das Item, ein Klick klappt die Leiste links wieder zu */
    private static void asideSlim(Ui u, Page p, double x, double top, double w, float t) {
        double h = 128 + (1 - t) * 60;
        float hp = u.hp("ore:railclose");
        u.rr(x, top, w, h, 18, c(0x0d1117, 0.78f + 0.08f * hp));
        u.strokeRr(x, top, w, h, 18, c(0xffffff, 0.08f + 0.08f * hp));
        double s = 48;
        if (p.item != null || p.iconId != null) u.f.item(iconOf(p), x + w / 2 - s / 2, top + 22, s, null);
        else u.drawIcon(p.icon, x + w / 2 - 18, top + 28, 36, c(p.iconColor != null ? lighten(p.iconColor) : lighten(Theme.accent().c1())), 1.6f);
        u.drawIcon("chevron-left", x + w / 2 - 9, top + 90, 18, c(hp > 0 ? TEXT_BRIGHT : DIM), 2.2f);
        u.hit("ore:railclose", x, top, w, h, 18);
    }

    /** Leuchtender Hintergrund hinter einer Kapitelüberschrift (nach Klick im Inhaltsverzeichnis). */
    private static void flash(Ui u, State st, int si, double x, double y, double w, double h) {
        if (st.flash != si) return;
        float a = st.flashAlpha(System.currentTimeMillis());
        if (a <= 0) return;
        Theme.Accent ac = Theme.accent();
        u.rr(x - 12, y - 7, w + 12, h, 10, c(ac.c1(), 0.20f * a));
        u.strokeRr(x - 12, y - 7, w + 12, h, 10, c(lighten(ac.c1()), 0.45f * a));
        u.rr(x - 12, y - 7, 4, h, 2, c(lighten(ac.c1()), 0.95f * a));
    }

    // ------------------------------------------------------------------ Bausteine

    private static double block(Ui u, MeepediaIndex idx, Page p, Page.Block b, double x, double y, double w, Rectangle2D view, State st) {
        return switch (b) {
            case Page.Para pa -> para(u, pa.text(), x, y + 2, Math.min(w, 640), Fonts.inter(Fonts.REGULAR, 14.5f), SOFT, view, LINE) + 2;
            case Page.Recipes r -> recipes(u, idx, r, x, y + 8, w, view, st);
            case Page.BreakTable t -> breakTable(u, idx, p, t, x, y + 10, w, view, st);
            case Page.Chips ch -> chips(u, ch.chips(), x, y + 8, w, false);
            case Page.Pills pl -> {
                List<String[]> l = new ArrayList<>();
                for (String s : pl.pills()) l.add(new String[]{s, null});
                yield chips(u, l, x, y + 10, w, true);
            }
            case Page.LootRows lr -> lootRows(u, lr, x, y + 10, w, view);
            case Page.ItemChips ic -> itemChips(u, ic, x, y + 8, w, view);
            case Page.Sounds so -> sounds(u, so, x, y + 10, w);
            case Page.Song sg -> song(u, sg, x, y + 10, Math.min(w, 640));
            case Page.OreChart oc -> oreChart(u, idx, oc, x, y + 10, Math.min(w, 640), view);
            case Page.Brew br -> de.lordmeep.meepedia.BrewView.articleSteps(u, idx, br.bottle(), x, y + 10, w, view);
        };
    }

    /** kleines Höhendiagramm: links die beste Höhe, rechts die Verteilung (Y nach rechts), Klick öffnet die Erz-Seite */
    private static double oreChart(Ui u, MeepediaIndex idx, Page.OreChart oc, double x, double y, double w, Rectangle2D view) {
        var od = de.lordmeep.meepedia.data.OreData.of(idx);
        var d = od.dim(oc.dim());
        var o = d == null ? null : d.ore(oc.key());
        if (o == null) return y;
        double h = 150;
        String id = "go:ores:" + o.key;
        float hp = u.hp(id);
        u.rr(x, y, w, h, 14, c(Ui.mix(0x0d1117, o.color, 0.06f + 0.04f * hp), 0.9f));
        u.strokeRr(x, y, w, h, 14, c(o.color, 0.25f + 0.25f * hp));
        double[] cur = de.lordmeep.meepedia.data.OreData.curve(d, o, null, o.onlyExtra());
        boolean common = de.lordmeep.meepedia.OresView.usesCommon(o, null);
        var bb = de.lordmeep.meepedia.OresView.best(d, o, cur, null);
        int best = bb.flat() ? Integer.MIN_VALUE : bb.y();
        u.text(bb.flat() ? "ANY HEIGHT" : "BEST HEIGHT", x + 18, y + 18, Fonts.inter(Fonts.SEMIBOLD, 10.5f), c(o.color));
        u.text(bb.label(), x + 18, y + 34, Fonts.display(bb.flat() ? 18 : 28), c(TEXT_BRIGHT));
        u.text(d.name + (o.onlyExtra() ? " · some biomes" : ""), x + 18, y + 74, Fonts.inter(Fonts.REGULAR, 12), c(MUTED));
        u.text("Open ore heights", x + 18, y + h - 34, Fonts.inter(Fonts.SEMIBOLD, 12.5f), c(hp > 0 ? TEXT_BRIGHT : lighten(Theme.accent().c1())));
        u.drawIcon("arrow-right", x + 128, y + h - 33, 14, c(hp > 0 ? TEXT_BRIGHT : lighten(Theme.accent().c1())), 2f);
        // Diagramm: in der Oberwelt unter Tage (bis knapp über den Meeresspiegel), wenn das Erz dort vorkommt
        int lo = d.minY, hi = d.maxY;
        if (common && d.id.getPath().equals("overworld")) hi = Math.min(d.maxY, d.seaLevel + 8);
        double cx = x + 180, cw = w - 180 - 18, cy = y + 20, ch = h - 52;
        double max = 0;
        for (int yy = lo; yy <= hi; yy++) max = Math.max(max, cur[yy - d.minY]);
        if (max > 0) {
            java.awt.geom.Path2D area = new java.awt.geom.Path2D.Double(), line = new java.awt.geom.Path2D.Double();
            area.moveTo(cx, cy + ch);
            for (int yy = lo; yy <= hi; yy++) {
                double px = cx + (yy - lo) / (double) Math.max(1, hi - lo) * cw, py = cy + ch - cur[yy - d.minY] / max * ch * 0.92;
                area.lineTo(px, py);
                if (yy == lo) line.moveTo(px, py);
                else line.lineTo(px, py);
            }
            area.lineTo(cx + cw, cy + ch);
            area.closePath();
            u.g.setPaint(c(o.color, 0.18f));
            u.g.fill(area);
            u.g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            u.g.setPaint(c(o.color, 0.95f));
            u.g.draw(line);
            if (best >= lo && best <= hi) {
                double bx = cx + (best - lo) / (double) Math.max(1, hi - lo) * cw, by = cy + ch - cur[best - d.minY] / max * ch * 0.92;
                u.g.setPaint(c(0xffffff));
                u.g.fill(new java.awt.geom.Ellipse2D.Double(bx - 4, by - 4, 8, 8));
            }
        }
        u.g.setPaint(c(0xffffff, 0.10f));
        u.g.fill(new Rectangle2D.Double(cx, cy + ch, cw, 1));
        Font af = Fonts.inter(Fonts.MEDIUM, 10.5f);
        int step = hi - lo > 200 ? 64 : 32;
        for (int yy = (int) Math.ceil(lo / (double) step) * step; yy <= hi; yy += step) {
            double px = cx + (yy - lo) / (double) Math.max(1, hi - lo) * cw;
            u.g.setPaint(c(0xffffff, yy == 0 ? 0.14f : 0.05f));
            u.g.fill(new Rectangle2D.Double(px, cy, 1, ch));
            u.textMid(Integer.toString(yy), px - u.width(Integer.toString(yy), af) / 2, cy + ch + 12, af, c(DIM));
        }
        Rectangle2D r = new Rectangle2D.Double(x, y, w, h);
        if (view != null) r = r.createIntersection(view);
        if (r.getWidth() > 0 && r.getHeight() > 0) u.hit(id, r.getX(), r.getY(), r.getWidth(), r.getHeight(), 14);
        return y + h + 6;
    }

    /** Absatz mit [[id|Text]]-Links, umbrochen. Liefert die y-Position darunter. */
    public static double para(Ui u, String text, double x, double y, double w, Font f, int color, Rectangle2D view, double line) {
        List<String[]> words = new ArrayList<>(); // {Wort, Link oder null}
        int i = 0;
        while (i < text.length()) {
            int s = text.indexOf("[[", i);
            String plain = s < 0 ? text.substring(i) : text.substring(i, s);
            for (String wd : plain.split(" ", -1)) words.add(new String[]{wd, null});
            if (s < 0) break;
            int e = text.indexOf("]]", s);
            if (e < 0) break;
            String inner = text.substring(s + 2, e);
            String id = inner.contains("|") ? inner.substring(0, inner.indexOf('|')) : inner;
            String label = inner.contains("|") ? inner.substring(inner.indexOf('|') + 1) : inner;
            String[] lw = label.split(" ");
            // Satzzeichen direkt nach dem Link an das letzte Wort hängen
            for (int k = 0; k < lw.length; k++) words.add(new String[]{lw[k], id});
            i = e + 2;
            // ein angehängtes Satzzeichen ohne Leerzeichen
            if (i < text.length() && text.charAt(i) != ' ') {
                int sp = text.indexOf(' ', i);
                String tail = sp < 0 ? text.substring(i) : text.substring(i, sp);
                if (!tail.contains("[[")) {
                    words.add(new String[]{"\u0000" + tail, null});
                    i = sp < 0 ? text.length() : sp;
                }
            }
        }
        double space = u.width(" ", f), cx = x, cy = y;
        boolean first = true, bold = false;
        Font bf = Fonts.inter(Fonts.SEMIBOLD, f.getSize2D());
        for (String[] wd : words) {
            if (wd[0].isEmpty()) continue;
            boolean glue = wd[0].charAt(0) == '\u0000';
            String t = glue ? wd[0].substring(1) : wd[0];
            boolean startB = t.startsWith("**"), endB;
            if (startB) {
                bold = true;
                t = t.substring(2);
            }
            endB = t.contains("**");
            t = t.replace("**", "");
            Font wf = bold ? bf : f;
            if (endB) bold = false;
            double ww = u.width(t, wf);
            if (!first && !glue && cx + space + ww > x + w) {
                cx = x;
                cy += line;
            } else if (!first && !glue) cx += space;
            boolean link = wd[1] != null;
            String hid = link ? "go:" + target(wd[1]) : null;
            float hp = link ? u.hp(hid) : 0;
            u.text(t, cx, cy, wf, c(link ? Ui.mix(LINK, 0xbae6fd, hp) : bold || endB || startB ? TEXT_BRIGHT : color));
            if (link) {
                if (hp > 0) u.rr(cx, cy + f.getSize2D() + 3, ww, 1, 0, c(0xbae6fd, hp));
                hit(u, hid, cx - 1, cy - 2, ww + 2, f.getSize2D() + 8, view);
            }
            cx += ww;
            first = false;
        }
        return cy + line;
    }

    /** „minecraft:coal“ → „item:minecraft:coal“; „structure:…“/„feature:…“ bleiben. */
    /** Icon einer Seite: eigenes (Tränke) oder das Item; Flaschen ohne Trank als Wasserflasche statt „Uncraftable“ */
    static String iconOf(Page p) {
        if (p.iconId != null) return p.iconId;
        String id = Names.id(p.item);
        if (id.equals("minecraft:potion") || id.equals("minecraft:splash_potion") || id.equals("minecraft:lingering_potion") || id.equals("minecraft:tipped_arrow"))
            return id + "#minecraft:water";
        return id;
    }

    public static String target(String link) {
        return link.startsWith("brewing:") || link.startsWith("enchant:") || link.startsWith("trades:") || link.startsWith("biome:") || link.startsWith("cmd:") || link.startsWith("item:") || link.startsWith("structure:") || link.startsWith("feature:") || link.startsWith("mob:") ? link : "item:" + link;
    }

    /** Listen mit „and N more“, die aufgeklappt wurden (die Liste selbst ist der Schlüssel) */
    private static final java.util.Set<Object> EXPANDED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** Klick auf „and N more“ / „Show less“ */
    public static boolean toggleMore(String id) {
        if (!id.startsWith("more:")) return false;
        int h = Integer.parseInt(id.substring(5));
        Object hit = MORE_IDS.get(h);
        if (hit != null && !EXPANDED.remove(hit)) EXPANDED.add(hit);
        return true;
    }

    private static final java.util.Map<Integer, Object> MORE_IDS = new java.util.HashMap<>();

    private static double moreLink(Ui u, Object list, int more, double x, double y, Rectangle2D view) {
        int key = System.identityHashCode(list);
        MORE_IDS.put(key, list);
        String id = "more:" + key;
        boolean open = EXPANDED.contains(list);
        float hp = u.hp(id);
        Font mf = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
        String t = open ? "Show less" : "and " + more + " more";
        double tw = u.width(t, mf);
        u.text(t, x, y, mf, c(Ui.mix(0x7dd3fc, 0xbae6fd, hp)));
        u.drawIcon(open ? "chevron-up" : "chevron-down", x + tw + 6, y + 2, 13, c(Ui.mix(0x7dd3fc, 0xbae6fd, hp)), 2f);
        hit(u, id, x - 4, y - 4, tw + 26, 24, view);
        return y;
    }

    private static double itemChips(Ui u, Page.ItemChips ic, double x, double y, double w, Rectangle2D view) {
        Font f = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
        double cx = x, cy = y;
        boolean all = EXPANDED.contains(ic.items());
        int shown = all ? ic.items().size() : ic.items().size() - ic.more();
        for (String[] it : ic.items().subList(0, Math.max(0, shown))) {
            double cw = u.width(it[1], f) + 44;
            if (cx + cw > x + w && cx > x) {
                cx = x;
                cy += 38;
            }
            String hid = "go:item:" + it[0];
            float hp = u.hp(hid);
            u.rr(cx, cy, cw, 30, 15, c(0xffffff, 0.04f + 0.05f * hp));
            u.strokeRr(cx, cy, cw, 30, 15, c(0xffffff, 0.09f + 0.08f * hp));
            u.f.item(it[0], cx + 7, cy + 6, 18, view);
            u.textMid(it[1], cx + 32, cy + 15, f, c(hp > 0 ? TEXT_BRIGHT : SOFT));
            hit(u, hid, cx, cy, cw, 30, view);
            cx += cw + 8;
        }
        cy += 30;
        if (ic.more() > 0) {
            moreLink(u, ic.items(), ic.more(), x, cy + 10, view);
            cy += 28;
        }
        return cy + 6;
    }

    private static double chips(Ui u, List<String[]> chips, double x, double y, double w, boolean amber) {
        Font f = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
        double cx = x, cy = y;
        for (String[] ch : chips) {
            double cw = u.width(ch[0], f) + 22;
            if (cx + cw > x + w && cx > x) {
                cx = x;
                cy += 36;
            }
            boolean link = ch.length > 1 && ch[1] != null;
            String hid = link ? "go:" + target(ch[1]) : null;
            float hp = link ? u.hp(hid) : 0;
            u.rr(cx, cy, cw, 28, 14, c(amber ? 0xfbbf24 : 0xffffff, amber ? 0.10f : 0.05f + 0.05f * hp));
            u.strokeRr(cx, cy, cw, 28, 14, c(amber ? 0xfbbf24 : link ? LINK : 0xffffff, amber ? 0.35f : link ? 0.30f + 0.3f * hp : 0.09f));
            u.textMid(ch[0], cx + 11, cy + 14, f, c(amber ? 0xfde68a : link ? Ui.mix(LINK, 0xbae6fd, hp) : SOFT));
            if (link) u.hit(hid, cx, cy, cw, 28, 14);
            cx += cw + 8;
        }
        return cy + 28 + 6;
    }

    // ---------- Sounds

    private static double sounds(Ui u, Page.Sounds so, double x, double y, double w) {
        Font f = Fonts.inter(Fonts.SEMIBOLD, 13);
        Theme.Accent a = Theme.accent();
        double cx = x, cy = y;
        for (Page.SoundBtn b : so.sounds()) {
            double cw = u.width(b.label(), f) + 48;
            if (cx + cw > x + w && cx > x) {
                cx = x;
                cy += 42;
            }
            String hid = "snd:" + b.pitch() + "@" + b.event();
            float hp = u.hp(hid);
            float g = de.lordmeep.meepedia.SoundPlayer.glow(b.event(), b.pitch());
            u.rr(cx, cy, cw, 34, 17, c(Ui.mix(0xffffff, a.c1(), Math.max(g, hp * 0.4f)), 0.05f + 0.06f * hp + 0.16f * g));
            u.strokeRr(cx, cy, cw, 34, 17, c(lighten(a.c1()), 0.18f + 0.25f * hp + 0.5f * g));
            u.rr(cx + 5, cy + 5, 24, 24, 12, c(a.c1(), 0.25f + 0.35f * Math.max(hp, g)));
            glyph(u, "play", cx + 9, cy + 9, 16, TEXT_BRIGHT);
            u.textMid(b.label(), cx + 37, cy + 17, f, c(hp > 0 || g > 0 ? TEXT_BRIGHT : SOFT));
            u.hit(hid, cx, cy, cw, 34, 17);
            cx += cw + 8;
        }
        return cy + 34 + 6;
    }

    /** Player für eine Musikplatte: Platte, Titel, Fortschritt, Play/Pause, Neustart. */
    private static double song(Ui u, Page.Song sg, double x, double y, double w) {
        Theme.Accent a = Theme.accent();
        boolean cur = de.lordmeep.meepedia.SoundPlayer.isCurrent(sg);
        boolean playing = cur && !de.lordmeep.meepedia.SoundPlayer.isPaused();
        double el = cur ? de.lordmeep.meepedia.SoundPlayer.elapsed() : 0;
        double h = 132;
        u.rr(x, y, w, h, 18, c(0xffffff, 0.04f));
        u.strokeRr(x, y, w, h, 18, c(0xffffff, 0.09f));
        // Platte
        double d = 100, vx = x + 16, vy = y + (h - d) / 2;
        vinyl(u, vx, vy, d, el * 2.2, playing);
        // Text
        double tx = vx + d + 20, tw = x + w - tx - 20;
        u.text(u.fit(sg.title(), Fonts.display(22), tw - 60), tx, y + 18, Fonts.display(22), c(TEXT_BRIGHT));
        u.text(sg.artist().isEmpty() ? "Music disc" : sg.artist(), tx, y + 50, Fonts.inter(Fonts.MEDIUM, 13.5f), c(MUTED));
        // Knöpfe rechts oben
        double bs = 44, bx = x + w - 20 - bs, by = y + 16;
        float hp = u.hp("song:toggle");
        u.rr(bx, by, bs, bs, bs / 2, c(Ui.mix(a.c1(), 0xffffff, 0.15f * hp)));
        glyph(u, playing ? "pause" : "play", bx + 10, by + 10, 24, 0xffffff);
        u.hit("song:toggle", bx, by, bs, bs, bs / 2);
        if (cur) {
            double rx = bx - 8 - 34, ry = by + 5;
            float hr = u.hp("song:restart");
            u.rr(rx, ry, 34, 34, 17, c(0xffffff, 0.06f + 0.08f * hr));
            u.drawIcon("refresh", rx + 9, ry + 9, 16, c(hr > 0 ? TEXT_BRIGHT : SOFT), 2.2f);
            u.hit("song:restart", rx, ry, 34, 34, 17);
            float hs = u.hp("song:stop");
            double sx = rx - 8 - 34;
            u.rr(sx, ry, 34, 34, 17, c(0xffffff, 0.06f + 0.08f * hs));
            glyph(u, "stop", sx + 9, ry + 9, 16, hs > 0 ? TEXT_BRIGHT : SOFT);
            u.hit("song:stop", sx, ry, 34, 34, 17);
        }
        // Fortschritt
        double py = y + h - 40, pw = tw;
        double frac = sg.seconds() > 0 ? Math.min(1, el / sg.seconds()) : 0;
        u.rr(tx, py, pw, 6, 3, c(0xffffff, 0.10f));
        if (frac > 0) u.rr(tx, py, Math.max(6, pw * frac), 6, 3, c(lighten(a.c1())));
        if (cur) u.rr(tx + pw * frac - 6, py - 3, 12, 12, 6, c(0xffffff));
        Font tf = Fonts.inter(Fonts.MEDIUM, 12);
        u.text(SoundInfo.time(el), tx, py + 14, tf, c(MUTED));
        u.textRight(SoundInfo.time(sg.seconds()), tx + pw, py + 14, tf, c(MUTED));
        if (!cur) u.textMid("Plays through your Interface volume", tx + pw / 2 - u.width("Plays through your Interface volume", tf) / 2, py + 20, tf, c(DIM));
        return y + h + 4;
    }

    /** Gefüllte Abspiel-Symbole: play, pause, stop (size = 24er-Raster). */
    public static void glyph(Ui u, String name, double x, double y, double size, int color) {
        double k = size / 24.0;
        switch (name) {
            case "play" -> de.lordmeep.meep.ui.Icons.play(u.g, x + k, y, size, c(color));
            case "pause" -> {
                u.rr(x + 6 * k, y + 5 * k, 4 * k, 14 * k, 1.2 * k, c(color));
                u.rr(x + 14 * k, y + 5 * k, 4 * k, 14 * k, 1.2 * k, c(color));
            }
            default -> u.rr(x + 6 * k, y + 6 * k, 12 * k, 12 * k, 2 * k, c(color));
        }
    }

    /** Schallplatte, dreht sich beim Abspielen (angle in Bogenmaß). */
    public static void vinyl(Ui u, double x, double y, double d, double angle, boolean spinning) {
        Theme.Accent a = Theme.accent();
        java.awt.Graphics2D g = u.g;
        java.awt.geom.Ellipse2D.Double disc = new java.awt.geom.Ellipse2D.Double(x, y, d, d);
        g.setColor(c(0x050608));
        g.fill(disc);
        double cx = x + d / 2, cy = y + d / 2;
        java.awt.Stroke ks = g.getStroke();
        g.setStroke(new java.awt.BasicStroke((float) Math.max(0.8, d / 120)));
        for (double r = d * 0.46; r > d * 0.2; r -= d * 0.035) {
            g.setColor(c(0xffffff, 0.05f));
            g.draw(new java.awt.geom.Ellipse2D.Double(cx - r, cy - r, r * 2, r * 2));
        }
        g.setStroke(ks);
        // Glanz, der mitdreht
        java.awt.Shape clip = g.getClip();
        g.clip(disc);
        java.awt.geom.AffineTransform at = g.getTransform();
        g.rotate(angle, cx, cy);
        g.setPaint(new java.awt.GradientPaint((float) cx, (float) (cy - d / 2), c(0xffffff, 0.16f), (float) cx, (float) cy, c(0xffffff, 0f)));
        g.fill(new java.awt.geom.Arc2D.Double(x, y, d, d, 60, 40, java.awt.geom.Arc2D.PIE));
        g.fill(new java.awt.geom.Arc2D.Double(x, y, d, d, 240, 40, java.awt.geom.Arc2D.PIE));
        g.setTransform(at);
        g.setClip(clip);
        // Etikett
        double l = d * 0.36;
        g.setColor(c(a.c1()));
        g.fill(new java.awt.geom.Ellipse2D.Double(cx - l / 2, cy - l / 2, l, l));
        g.setColor(c(0xffffff, 0.25f));
        double l2 = l * 0.7;
        g.draw(new java.awt.geom.Ellipse2D.Double(cx - l2 / 2, cy - l2 / 2, l2, l2));
        double hole = d * 0.05;
        g.setColor(c(0x050608));
        g.fill(new java.awt.geom.Ellipse2D.Double(cx - hole / 2, cy - hole / 2, hole, hole));
    }

    // ---------- Rezepte

    private static double recipes(Ui u, MeepediaIndex idx, Page.Recipes r, double x, double y, double w, Rectangle2D view, State st) {
        int per = Math.max(1, r.pageSize()), n = r.recipes().size();
        int pages = (n + per - 1) / per;
        int pg = Math.max(0, Math.min(pages - 1, st.recipePage.getOrDefault(r, 0)));
        st.recipePage.put(r, pg);
        double cx = x, cy = y, rowH = 0;
        for (MeepediaIndex.RecipeEntry e : r.recipes().subList(pg * per, Math.min(n, pg * per + per))) {
            RecipeDisplay d = e.display();
            double[] size = boxSize(d);
            boolean canFill = fill != null && fill.fits(e);
            double bh = size[1] + (canFill ? FILL_H : 0);
            if (cx + size[0] > x + w && cx > x) {
                cx = x;
                cy += rowH + 12;
                rowH = 0;
            }
            boxMissing = canFill ? fill.missing(e) : java.util.Set.of();
            recipeBox(u, idx, d, cx, cy, size[0], bh, view, st);
            if (canFill) fillButton(u, e, cx, cy + bh - FILL_H, size[0], view);
            boxMissing = java.util.Set.of();
            cx += size[0] + 12;
            rowH = Math.max(rowH, bh);
        }
        cy += rowH;
        if (pages > 1) {
            // Blättern: ‹  Page 2 of 5 · 30 recipes  ›
            cy += 12;
            int key = st.pagers.size();
            st.pagers.add(r);
            Theme.Accent a = Theme.accent();
            double bs = 30;
            for (int dir : new int[]{-1, 1}) {
                double bx = dir < 0 ? x : x + bs + 12 + 190 + 12;
                boolean on = dir < 0 ? pg > 0 : pg < pages - 1;
                String id = "rpage:" + key + ":" + dir;
                float hp = on ? u.hp(id) : 0;
                u.rr(bx, cy, bs, bs, bs / 2, on ? c(Ui.mix(0xffffff, a.c1(), hp), 0.07f + 0.15f * hp) : c(0xffffff, 0.03f));
                u.strokeRr(bx, cy, bs, bs, bs / 2, c(on ? lighten(a.c1()) : 0xffffff, on ? 0.25f + 0.4f * hp : 0.06f));
                chevron(u, bx + bs / 2, cy + bs / 2, 5, dir < 0, on ? (hp > 0 ? TEXT_BRIGHT : SOFT) : DIM);
                if (on) hit(u, id, bx, cy, bs, bs, view);
            }
            Font pf = Fonts.inter(Fonts.MEDIUM, 13);
            String label = "Page " + (pg + 1) + " of " + pages + "  \u00b7  " + n + " recipes";
            u.textMid(label, x + bs + 12 + 95 - u.width(label, pf) / 2, cy + bs / 2, pf, c(MUTED));
            cy += bs;
        }
        return cy + 6;
    }

    /** Pfeil für die Blätter-Knöpfe */
    private static void chevron(Ui u, double cx, double cy, double s, boolean left, int col) {
        java.awt.Graphics2D g = u.g;
        java.awt.Stroke old = g.getStroke();
        g.setStroke(new java.awt.BasicStroke(2f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
        g.setColor(c(col));
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
        double d = left ? 1 : -1;
        p.moveTo(cx + s * 0.5 * d, cy - s);
        p.lineTo(cx - s * 0.5 * d, cy);
        p.lineTo(cx + s * 0.5 * d, cy + s);
        g.draw(p);
        g.setStroke(old);
    }

    private static final double S = 36, G = 4, PAD = 12;

    /** Aus einer Werkbank/einem Ofen geöffnet: Rezepte bekommen einen „Fill“-Knopf. Null = nicht möglich. */
    public interface FillContext {
        boolean fits(MeepediaIndex.RecipeEntry e);

        /** Zutaten-Indizes, die fehlen */
        java.util.Set<Integer> missing(MeepediaIndex.RecipeEntry e);

        String where();
    }

    public static FillContext fill;
    private static java.util.Set<Integer> boxMissing = java.util.Set.of();
    private static final double FILL_H = 40;

    private static double[] boxSize(RecipeDisplay d) {
        if (d instanceof ShapedCraftingRecipeDisplay || d instanceof ShapelessCraftingRecipeDisplay)
            return new double[]{PAD + 3 * S + 2 * G + 14 + 22 + 14 + 48 + PAD, PAD * 2 + 3 * S + 2 * G};
        if (d instanceof SmithingRecipeDisplay) return new double[]{PAD + 3 * S + 2 * G + 14 + 22 + 14 + 48 + PAD, PAD * 2 + 48};
        return new double[]{PAD + S + 14 + 22 + 14 + 48 + PAD, PAD * 2 + 48};
    }

    private static void recipeBox(Ui u, MeepediaIndex idx, RecipeDisplay d, double x, double y, double w, double h, Rectangle2D view, State st) {
        u.rr(x, y, w, h, 14, c(0xffffff, 0.03f));
        u.strokeRr(x, y, w, h, 14, c(0xffffff, 0.07f));
        double gx = x + PAD, gy = y + PAD;
        double midY;
        if (d instanceof ShapedCraftingRecipeDisplay s) {
            for (int r = 0; r < 3; r++)
                for (int c = 0; c < 3; c++) {
                    SlotDisplay sd = r < s.height() && c < s.width() ? s.ingredients().get(r * s.width() + c) : null;
                    miss = sd != null && boxMissing.contains(r * s.width() + c);
                    slot(u, idx, sd, gx + c * (S + G), gy + r * (S + G), S, view, st, false);
                }
            midY = gy + (3 * S + 2 * G) / 2;
            gx += 3 * S + 2 * G;
        } else if (d instanceof ShapelessCraftingRecipeDisplay s) {
            int n = s.ingredients().size();
            for (int i = 0; i < 9; i++) {
                // ein einzelnes Item steht in der Mitte (wie im Wiki), sonst der Reihe nach
                SlotDisplay sd = n == 1 ? (i == 4 ? s.ingredients().get(0) : null) : i < n ? s.ingredients().get(i) : null;
                miss = sd != null && boxMissing.contains(n == 1 ? 0 : i);
                slot(u, idx, sd, gx + (i % 3) * (S + G), gy + (i / 3) * (S + G), S, view, st, false);
            }
            midY = gy + (3 * S + 2 * G) / 2;
            gx += 3 * S + 2 * G;
        } else if (d instanceof SmithingRecipeDisplay s) {
            SlotDisplay[] in = {s.template(), s.base(), s.addition()};
            for (int i = 0; i < 3; i++) slot(u, idx, in[i], gx + i * (S + G), gy + 6, S, view, st, false);
            midY = gy + 24;
            gx += 3 * S + 2 * G;
        } else {
            SlotDisplay in = d instanceof FurnaceRecipeDisplay f ? f.ingredient() : d instanceof StonecutterRecipeDisplay sc ? sc.input() : null;
            miss = boxMissing.contains(0);
            slot(u, idx, in, gx, gy + 6, S, view, st, false);
            midY = gy + 24;
            gx += S;
        }
        miss = false;
        String icon = d instanceof FurnaceRecipeDisplay ? "flame" : "arrow-right";
        u.drawIcon(icon, gx + 14, midY - 11, 22, c(DIM), 2f);
        slot(u, idx, d.result(), gx + 14 + 22 + 14, midY - 24, 48, view, st, true);
    }

    private static boolean miss;

    /** „Fill“-Knopf unter einem Rezept (nur aus Werkbank/Ofen). Klick: einmal, Shift: so viele wie möglich. */
    private static void fillButton(Ui u, MeepediaIndex.RecipeEntry e, double x, double y, double w, Rectangle2D view) {
        Theme.Accent a = Theme.accent();
        boolean ok = boxMissing.isEmpty();
        String id = "fill:" + e.id();
        float hp = ok ? u.hp(id) : 0;
        double bx = x + PAD, by = y + 2, bw = w - PAD * 2, bh = 28;
        if (ok) {
            u.rr(bx, by, bw, bh, 14, c(Ui.mix(a.c1(), 0xffffff, 0.12f * hp), 0.85f));
            Font f = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
            String label = "Fill " + fill.where();
            u.textMid(label, bx + bw / 2 - u.width(label, f) / 2, by + bh / 2, f, c(0xffffff));
            hit(u, id, bx, by, bw, bh, view);
        } else {
            u.rr(bx, by, bw, bh, 14, c(0xf85149, 0.10f));
            Font f = Fonts.inter(Fonts.MEDIUM, 12.5f);
            String label = "Missing ingredients";
            u.textMid(label, bx + bw / 2 - u.width(label, f) / 2, by + bh / 2, f, c(0xff7b72));
        }
    }

    private static void slot(Ui u, MeepediaIndex idx, SlotDisplay sd, double x, double y, double size, Rectangle2D view, State st, boolean result) {
        Theme.Accent a = Theme.accent();
        if (result) {
            u.rr(x, y, size, size, 10, c(a.c1(), 0.08f));
            u.strokeRr(x, y, size, size, 10, c(lighten(a.c1()), 0.35f));
        } else if (miss) {
            u.rr(x, y, size, size, 8, c(0xf85149, 0.22f));
            u.strokeRr(x, y, size, size, 8, c(0xff7b72, 0.7f));
        } else u.rr(x, y, size, size, 8, c(0x000000, 0.30f));
        if (sd == null) return;
        List<Item> items = new ArrayList<>(new java.util.LinkedHashSet<Item>() {{ idx.collect(sd, this); }});
        if (items.isEmpty()) return;
        if (items.size() > 1) st.hasCycling = true;
        Item it = items.get((int) (st.cycle % items.size()));
        String id = Names.id(it);
        double is = size - (result ? 14 : 8);
        int count = sd instanceof SlotDisplay.ItemStackSlotDisplay s ? s.stack().count() : 1;
        // die Zahl zeichnet Minecraft über das Item (sonst liegt z. B. Glas halb darüber)
        u.f.item(id, x + (size - is) / 2, y + (size - is) / 2, is, view, count > 1 ? Integer.toString(count) : null);
        if (items.size() > 1) {
            // wechselnde Zutat: Linksklick = das gerade gezeigte Item, Rechtsklick = Auswahl aller passenden Items
            List<String> ids = new ArrayList<>();
            for (Item i : items) ids.add(Names.id(i));
            st.alts.add(new Alt(ids, id, x, y, size));
            u.rr(x + size - 9, y + 4, 5, 5, 2.5, c(lighten(Theme.accent().c1()), 0.8f));
            hit(u, "alt:" + (st.alts.size() - 1), x, y, size, size, view);
        } else hit(u, "go:item:" + id, x, y, size, size, view);
    }

    // ---------- Abbau-Tabelle

    private static double breakTable(Ui u, MeepediaIndex idx, Page p, Page.BreakTable t, double x, double y, double w, Rectangle2D view, State st) {
        net.minecraft.world.level.block.Block block = p.item instanceof BlockItem bi ? bi.getBlock() : null;
        if (block == null) return y;
        double tw = Math.min(w, 560), rh = 34;
        int rows = 1 + t.tools().size();
        double h = 32 + rows * rh + 46;
        u.rr(x, y, tw, h, 14, c(0xffffff, 0.03f));
        u.strokeRr(x, y, tw, h, 14, c(0xffffff, 0.07f));
        Font lf = Fonts.inter(Fonts.SEMIBOLD, 11.5f);
        u.text("TOOL", x + 16, y + 11, lf, c(MUTED));
        u.textRight("TIME", x + tw - 250, y + 11, lf, c(MUTED));
        u.textRight("RESULT", x + tw - 16, y + 11, lf, c(MUTED));
        double ry = y + 32;
        for (int i = 0; i < rows; i++) {
            String[] tool = i == 0 ? null : t.tools().get(i - 1);
            Item it = tool == null ? null : BuiltInRegistries.ITEM.getValue(Identifier.parse(tool[0]));
            double secs = PageBuilder.breakSeconds(idx, block, it, tool == null ? 0 : st.efficiency);
            boolean ok = PageBuilder.correctTool(idx, block, it);
            u.rr(x + 12, ry, tw - 24, 1, 0, c(0xffffff, 0.05f));
            if (tool != null) {
                u.f.item(tool[0], x + 16, ry + 7, 20, view);
                hit(u, "go:item:" + tool[0], x + 14, ry + 5, 24, 24, view);
            } else u.drawIcon("ban", x + 18, ry + 9, 16, c(DIM), 2f);
            Font nf = Fonts.inter(Fonts.MEDIUM, 13.5f);
            u.text(tool == null ? "No tool" : tool[1], x + 46, ry + 9, nf, c(tool == null ? MUTED : TEXT));
            String time = secs < 0 ? "—" : secs == 0 ? "instant" : PageBuilder.fmt(secs) + " s";
            u.textRight(time, x + tw - 250, ry + 9, Fonts.inter(Fonts.BOLD, 13.5f), c(ok ? TEXT_BRIGHT : 0xfca5a5));
            Font df = Fonts.inter(Fonts.MEDIUM, 12.5f);
            boolean gives = ok && !t.dropsText().equals("drops nothing");
            u.textRight(u.fit(ok ? t.dropsText() : "drops nothing", df, 215), x + tw - 16, ry + 10, df, c(gives ? 0x86efac : 0xfca5a5));
            ry += rh;
        }
        // Efficiency
        u.rr(x + 12, ry + 2, tw - 24, 1, 0, c(0xffffff, 0.06f));
        double ex = x + 16, ey = ry + 12;
        u.text("Efficiency", ex, ey + 5, Fonts.inter(Fonts.MEDIUM, 12.5f), c(MUTED));
        ex += 78;
        String[] lv = {"0", "I", "II", "III", "IV", "V"};
        for (int i = 0; i < lv.length; i++) {
            String id = "eff:" + i;
            boolean on = st.efficiency == i;
            float hp = u.hp(id);
            Theme.Accent a = Theme.accent();
            u.rr(ex, ey, 34, 26, 8, c(on ? a.c1() : 0xffffff, on ? 0.18f : 0.04f + 0.05f * hp));
            if (on) u.strokeRr(ex, ey, 34, 26, 8, c(lighten(a.c1()), 0.5f));
            Font ef = Fonts.inter(Fonts.SEMIBOLD, 12);
            u.textMid(lv[i], ex + 17 - u.width(lv[i], ef) / 2, ey + 13, ef, c(on ? TEXT_BRIGHT : MUTED));
            hit(u, id, ex, ey, 34, 26, view);
            ex += 38;
        }
        u.textRight("Hardness " + PageBuilder.fmt(t.hardness()), x + tw - 16, ey + 5, Fonts.inter(Fonts.MEDIUM, 12.5f), c(MUTED));
        return y + h + 6;
    }

    // ---------- Loot

    private static double lootRows(Ui u, Page.LootRows lr, double x, double y, double w, Rectangle2D view) {
        double tw = Math.min(w, 600), rh = 34;
        boolean all = EXPANDED.contains(lr.rows());
        List<String[]> rows = all ? lr.rows() : lr.rows().subList(0, Math.max(0, lr.rows().size() - lr.more()));
        double h = 30 + rows.size() * rh + 6 + (lr.more() > 0 ? 28 : 0);
        u.rr(x, y, tw, h, 14, c(0xffffff, 0.03f));
        u.strokeRr(x, y, tw, h, 14, c(0xffffff, 0.07f));
        Font lf = Fonts.inter(Fonts.SEMIBOLD, 11.5f);
        u.text(lr.firstHeader(), x + 16, y + 10, lf, c(MUTED));
        u.textRight(lr.amountHeader(), x + tw - 150, y + 10, lf, c(MUTED));
        u.textRight(lr.chanceHeader(), x + tw - 16, y + 10, lf, c(MUTED));
        double ry = y + 30;
        for (String[] r : rows) {
            u.rr(x + 12, ry, tw - 24, 1, 0, c(0xffffff, 0.05f));
            Font nf = Fonts.inter(Fonts.MEDIUM, 13.5f);
            double tx = x + 16;
            if (!r[0].isEmpty()) {
                u.f.item(r[0], tx, ry + 7, 20, view);
                tx += 30;
            }
            boolean link = r.length > 4 && r[4] != null;
            String hid = link ? "go:" + r[4] : null;
            float hp = link ? u.hp(hid) : 0;
            double nw = u.text(u.fit(r[1], nf, tw - 230), tx, ry + 9, nf, c(link ? Ui.mix(TEXT, 0xbae6fd, hp) : TEXT));
            if (link) hit(u, hid, x + 12, ry + 2, nw + (tx - x - 12) + 6, rh - 4, view);
            u.textRight(r[2], x + tw - 150, ry + 9, Fonts.inter(Fonts.BOLD, 13.5f), c(TEXT_BRIGHT));
            u.textRight(r[3], x + tw - 16, ry + 10, Fonts.inter(Fonts.MEDIUM, 12.5f), c(MUTED));
            ry += rh;
        }
        if (lr.more() > 0) moreLink(u, lr.rows(), lr.more(), x + 16, ry + 8, view);
        return y + h + 6;
    }

    // ------------------------------------------------------------------ rechte Spalte

    private static void aside(Ui u, MeepediaIndex idx, Page p, State st, double x, double top, double w, double vh) {
        double ih = 16 + 96 + 8 + p.props.size() * 25 + 10;
        u.rr(x, top, w, ih, 18, c(0x0d1117, 0.78f));
        u.strokeRr(x, top, w, ih, 18, c(0xffffff, 0.08f));
        // Darstellung
        double bx = x + 16, by = top + 16, bw = w - 32, bh = 96;
        u.g.setPaint(new java.awt.RadialGradientPaint(new java.awt.geom.Point2D.Double(bx + bw / 2, by + bh * 0.9), (float) (bw * 0.5),
                new float[]{0f, 1f}, new java.awt.Color[]{c(0x000000, 0.45f), c(0x000000, 0f)}));
        u.g.fill(new java.awt.geom.RoundRectangle2D.Double(bx, by, bw, bh, 28, 28));
        if (p.item != null || p.iconId != null) u.f.item(iconOf(p), bx + bw / 2 - 34, by + bh / 2 - 36, 68, null);
        else u.drawIcon(p.icon, bx + bw / 2 - 28, by + bh / 2 - 30, 56, c(p.iconColor != null ? lighten(p.iconColor) : lighten(Theme.accent().c1())), 1.6f);
        double ry = by + bh + 8;
        for (String[] pr : p.props) {
            u.rr(x + 16, ry + 24, w - 32, 1, 0, c(0xffffff, 0.06f));
            Font kf = Fonts.inter(Fonts.REGULAR, 13), vf = Fonts.inter(Fonts.SEMIBOLD, 13);
            u.text(pr[0], x + 18, ry + 5, kf, c(MUTED));
            u.textRight(u.fit(pr[1], vf, w - 160), x + w - 18, ry + 5, vf, c(TEXT_BRIGHT));
            ry += 25;
        }
        // Inhaltsverzeichnis
        double ty = top + ih + 14;
        double th = 16 + 22 + p.sections.size() * 26 + 8;
        if (ty + th > vh - 12) th = vh - 12 - ty;
        if (th < 60) return;
        u.rr(x, ty, w, th, 18, c(0x0d1117, 0.78f));
        u.strokeRr(x, ty, w, th, 18, c(0xffffff, 0.08f));
        u.text("CONTENTS", x + 20, ty + 16, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(MUTED));
        double ly = ty + 38;
        Theme.Accent a = Theme.accent();
        for (int i = 0; i < p.sections.size(); i++) {
            if (ly + 26 > ty + th) break;
            Page.Section s = p.sections.get(i);
            String hid = "toc:" + i;
            boolean on = i == st.active;
            float hp = u.hp(hid);
            double ix = x + 10 + (s.level == 1 ? 16 : 0);
            if (on) {
                u.rr(ix, ly, x + w - 10 - ix, 24, 8, c(a.c1(), 0.12f));
                u.rr(ix, ly + 4, 2, 16, 1, c(lighten(a.c1())));
            } else if (hp > 0) u.rr(ix, ly, x + w - 10 - ix, 24, 8, c(0xffffff, 0.04f * hp));
            Font nf = Fonts.inter(Fonts.MEDIUM, 12), tf = Fonts.inter(s.level == 0 || on ? Fonts.SEMIBOLD : Fonts.MEDIUM, 13);
            u.text(s.num, ix + 10, ly + 5, nf, c(DIM));
            u.text(u.fit(s.title, tf, w - 80), ix + 40, ly + 4, tf, c(on ? TEXT_BRIGHT : SOFT));
            u.hit(hid, ix, ly, x + w - 10 - ix, 24, 8);
            ly += 26;
        }
    }

    /** Bild einpassen (Seitenverhältnis bleibt), mittig. */
    public static void drawImage(Ui u, java.awt.image.BufferedImage img, double x, double y, double w, double h) {
        double k = Math.min(w / img.getWidth(), h / img.getHeight());
        double iw = img.getWidth() * k, ih = img.getHeight() * k;
        Object hint = u.g.getRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION);
        u.g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        u.g.drawImage(img, (int) Math.round(x + (w - iw) / 2), (int) Math.round(y + (h - ih) / 2), (int) Math.round(iw), (int) Math.round(ih), null);
        if (hint != null) u.g.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, hint);
    }

    private static void hit(Ui u, String id, double x, double y, double w, double h, Rectangle2D view) {
        Rectangle2D r = new Rectangle2D.Double(x, y, w, h);
        if (view != null) r = r.createIntersection(view);
        if (r.getWidth() > 0 && r.getHeight() > 0) u.hit(id, r.getX(), r.getY(), r.getWidth(), r.getHeight(), 6);
    }
}
