package de.lordmeep.meepedia;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.Shape;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.Names;
import de.lordmeep.meepedia.data.OreData;
import de.lordmeep.meepedia.data.OreData.Dim;
import de.lordmeep.meepedia.data.OreData.Ore;
import de.lordmeep.meepedia.data.OreData.Source;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

/**
 * Erz-Höhen: ein Querschnitt durch die Welt, jedes Erz eine Spalte (so breit, wie es in der Höhe Erz gibt), von hoch nach
 * tief sortiert. Rechts die Antwort auf „wo grabe ich?“ für das gewählte Erz, unten „was gibt es in dieser Höhe?“.
 */
public final class OresView {
    private OresView() {}

    public static final class State {
        public String dim;
        public String biome; // nicht mehr wählbar (immer null), bleibt für Seiten-Verknüpfungen
        public final Set<String> hidden = new HashSet<>();
        public String sel;
        /** angeklickte Höhe im Diagramm (bleibt stehen, bis man wieder klickt) */
        public Integer pin;
        public boolean biomeOpen;
        public boolean fresh = true;

        public String key() {
            return dim + "|" + sel + "|" + pin;
        }
    }

    /** Was in einer Spalte steht (für Beschriftung, Leiste „in dieser Höhe“ und rechte Spalte). */
    private record Col(Ore o, double[] c, Best best, double cx, double max) {}

    // ------------------------------------------------------------------ Zeichnen

    public static void draw(Ui u, MeepediaView.Model m, double cx, double top, double cw, double vh) {
        State s = m.ores;
        OreData data = OreData.of(m.index);
        if (data.dims.isEmpty()) {
            u.text("No ore data found in your game.", cx, top + 10, Fonts.inter(Fonts.SEMIBOLD, 15), c(SOFT));
            return;
        }
        Dim d = data.dim(s.dim);
        s.dim = d.id.toString();
        List<Ore> ores = new ArrayList<>();
        for (Ore o : d.ores) if (!o.blob && OreData.total(curve(d, o)) > 0) ores.add(o);
        if (ores.isEmpty()) return;
        // von hoch nach tief: je weiter rechts, desto tiefer graben
        Map<Ore, Double> sortY = new HashMap<>();
        for (Ore o : ores) {
            double[] cc = curve(d, o);
            Best b = best(d, o, cc, null);
            sortY.put(o, b.flat() ? (Math.max(d.minY, lowest(o, null)) + highest(o, d, null)) / 2.0 : (double) b.y());
        }
        ores.sort((a, b) -> Double.compare(sortY.get(b), sortY.get(a)));
        Ore sel = s.sel == null ? null : d.ore(s.sel);
        if (sel == null || !ores.contains(sel)) {
            sel = ores.get(ores.size() - 1);
            for (Ore o : ores) if (o.key.contains("diamond") || o.key.contains("ancient_debris")) sel = o;
            s.sel = sel.key;
        }

        header(u, data, d, cx, top, cw);
        double by = top + 62, bh = vh - 18 - by;
        // Leiste links aufgeklappt → rechte Spalte schmal (und umgekehrt)
        float p = MeepediaView.smooth(m.railP);
        double rw = 292 - (292 - 72) * p, gap = 16, chW = cw - rw - gap;
        Map<Ore, Col> cols = new LinkedHashMap<>();
        int look = chart(u, s, d, ores, sel, cols, cx, by, chW, bh);
        double sx = cx + chW + gap;
        if (p < 0.5f) {
            java.awt.Shape keep = u.g.getClip();
            u.g.clip(new java.awt.geom.RoundRectangle2D.Double(sx, by, rw, bh, 32, 32));
            side(u, s, d, ores, cols.get(sel), look, sx, by, 292, bh);
            u.g.setClip(keep);
            if (p > 0) u.strokeRr(sx, by, rw, bh, 16, c(0xffffff, 0.08f));
        } else sideSlim(u, d, cols.get(sel), sx, by, rw, bh, (p - 0.5f) * 2);
    }

    /** Menge je Höhe: was es fast überall gibt (bei Erzen nur aus manchen Biomen: genau diese) */
    private static double[] curve(Dim d, Ore o) {
        return OreData.curve(d, o, null, o.onlyExtra());
    }

    private static void card(Ui u, double x, double y, double w, double h) {
        u.rr(x, y, w, h, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, y, w, h, 16, c(0xffffff, 0.08f));
    }

    private static void header(Ui u, OreData data, Dim d, double cx, double top, double cw) {
        u.text("Ore heights", cx, top + 2, Fonts.display(24), c(TEXT_BRIGHT));
        u.text("Pick an ore to see where to mine it · wider = more of it at that height", cx, top + 34, Fonts.inter(Fonts.REGULAR, 13), c(MUTED));
        // rechts: Dimensionen als Umschalter
        Font f = Fonts.inter(Fonts.SEMIBOLD, 12.5f);
        double total = 6;
        for (Dim dd : data.dims) total += u.width(dd.name, f) + 28;
        double x = cx + cw - total, y = top + 6;
        u.rr(x, y, total, 36, 12, c(0xffffff, 0.05f));
        u.strokeRr(x, y, total, 36, 12, c(0xffffff, 0.09f));
        x += 3;
        for (Dim dd : data.dims) {
            boolean on = dd == d, nether = dd.id.getPath().contains("nether");
            double w = u.width(dd.name, f) + 28;
            String id = "ore:dim:" + dd.id;
            float p = u.hp(id);
            int tint = nether ? 0xfb923c : 0x7dd3fc;
            if (on) u.rr(x, y + 3, w, 30, 9, c(tint, 0.18f));
            else if (p > 0) u.rr(x, y + 3, w, 30, 9, c(0xffffff, 0.05f * p));
            u.textMid(dd.name, x + 14, y + 18, f, c(on ? TEXT_BRIGHT : p > 0 ? SOFT : MUTED));
            u.hit(id, x, y + 3, w, 30, 9);
            x += w;
        }
    }

    // ------------------------------------------------------------------ Diagramm

    /** Höhen-Achse: in der Oberwelt bekommt der Bereich bis Y 128 (wo man gräbt) 70 % der Höhe. */
    private static java.util.function.DoubleUnaryOperator scale(Dim d, double top, double bottom) {
        int lo = d.minY, hi = d.maxY + 1;
        int knee = 128;
        boolean squash = d.id.getPath().equals("overworld") && hi - knee > 120 && knee > lo;
        double h = bottom - top;
        if (!squash) return y -> bottom - (y - lo) / (double) (hi - lo) * h;
        return y -> y <= knee ? bottom - (y - lo) / (knee - lo) * 0.70 * h : bottom - 0.70 * h - (y - knee) / (hi - knee) * 0.30 * h;
    }

    private static int chart(Ui u, State s, Dim d, List<Ore> ores, Ore sel, Map<Ore, Col> cols, double x, double y, double w, double h) {
        card(u, x, y, w, h);
        u.hit("passive:orechart", x, y, w, h, 16);
        boolean over = d.id.getPath().equals("overworld"), nether = d.id.getPath().contains("nether");
        boolean anyTag = false;
        for (Ore o : ores) if (tag(d, o) != null) anyTag = true;
        double stripH = 58, labelsH = anyTag ? 80 : 66;
        double L = x + 52, R = x + w - 14, T = y + 14;
        double stripY = y + h - 12 - stripH;
        double B = stripY - 10 - labelsH;
        var Y = scale(d, T, B);
        Theme.Accent a = Theme.accent();
        java.awt.Shape keepClip = u.g.getClip();
        java.awt.geom.RoundRectangle2D plot = new java.awt.geom.RoundRectangle2D.Double(L, T, R - L, B - T, 20, 20);

        // ---- Hintergrund: Querschnitt durch die Welt
        u.g.clip(plot);
        if (over) {
            double sea = Y.applyAsDouble(d.seaLevel), zero = Y.applyAsDouble(0), bed = Y.applyAsDouble(d.minY + 5);
            u.g.setPaint(new java.awt.GradientPaint((float) L, (float) T, new java.awt.Color(0x0d1524), (float) L, (float) sea, new java.awt.Color(0x15202e)));
            u.g.fill(new Rectangle2D.Double(L, T, R - L, sea - T));
            u.g.setPaint(c(0x1c1f25));
            u.g.fill(new Rectangle2D.Double(L, sea, R - L, zero - sea));
            u.g.setPaint(c(0x14161b));
            u.g.fill(new Rectangle2D.Double(L, zero, R - L, bed - zero));
            hatch(u, L, bed, R - L, B - bed + 1);
            u.g.setPaint(c(0x4ade80, 0.35f));
            u.g.fill(new Rectangle2D.Double(L, sea - 0.75, R - L, 1.5));
            u.g.setPaint(c(0xffffff, 0.14f));
            for (double xx = L; xx < R; xx += 6) u.g.fill(new Rectangle2D.Double(xx, zero - 0.5, 2, 1));
        } else {
            u.g.setPaint(c(nether ? 0x1d1416 : 0x15171c));
            u.g.fill(new Rectangle2D.Double(L, T, R - L, B - T));
            if (nether) {
                double lava = Y.applyAsDouble(d.seaLevel), bed = Y.applyAsDouble(d.minY + 5);
                u.g.setPaint(new java.awt.GradientPaint((float) L, (float) lava, new java.awt.Color(0x3a1a0e), (float) L, (float) bed, new java.awt.Color(0x2a120b)));
                u.g.fill(new Rectangle2D.Double(L, lava, R - L, bed - lava));
                u.g.setPaint(c(0xfb923c, 0.45f));
                u.g.fill(new Rectangle2D.Double(L, lava - 0.75, R - L, 1.5));
                hatch(u, L, bed, R - L, B - bed + 1);
                double roof = Y.applyAsDouble(d.maxY - 4);
                hatch(u, L, T - 1, R - L, roof - T + 1);
            }
        }
        u.g.setClip(keepClip);

        // ---- Achse
        Font af = Fonts.inter(Fonts.MEDIUM, 11);
        int[] ticks = over ? new int[]{d.maxY + 1, 256, 192, 128, 96, 64, 32, 0, -32, d.minY} : ticks(d);
        Minecraft mc = Minecraft.getInstance();
        Integer you = null;
        if (mc != null && mc.player != null && mc.level != null && mc.level.dimension().identifier().equals(d.id)) you = mc.player.getBlockY();
        for (int t : ticks) {
            if (t < d.minY || t > d.maxY + 1) continue;
            double ty = t > d.maxY ? T + 1 : Y.applyAsDouble(t);
            if (you != null && Math.abs(ty - Y.applyAsDouble(you + 0.5)) < 13) continue;
            u.textRight(Integer.toString(Math.min(t, d.maxY + 1)), L - 10, ty - 8, af, c(MUTED));
            u.g.setPaint(c(0xffffff, 0.2f));
            u.g.fill(new Rectangle2D.Double(L - 5, ty - 0.5, 5, 1));
        }
        if (over) {
            // Knick: ab hier ist die Achse gestaucht
            double ky = Y.applyAsDouble(128);
            Path2D z = new Path2D.Double();
            z.moveTo(L - 9, ky - 3);
            z.lineTo(L - 5, ky - 6);
            z.lineTo(L - 1, ky - 3);
            z.moveTo(L - 9, ky + 2);
            z.lineTo(L - 5, ky - 1);
            z.lineTo(L - 1, ky + 2);
            u.g.setPaint(c(DIM));
            u.g.setStroke(new BasicStroke(1.2f));
            u.g.draw(z);
        }
        Font zf = Fonts.inter(Fonts.SEMIBOLD, 10.5f);
        if (over) {
            zone(u, "SEA LEVEL · " + d.seaLevel, R - 10, Y.applyAsDouble(d.seaLevel) - 16, zf, 0x86efac);
            // links: dort ist unten fast nichts (Emerald und Kohle liegen hoch)
            u.text("DEEPSLATE · 0", L + 10, Y.applyAsDouble(0) - 16, zf, c(MUTED, 0.9f));
            u.text("BEDROCK", L + 10, Y.applyAsDouble(d.minY + 5) - 15, zf, c(0xa1a1aa, 0.9f));
            u.textRight("Above sea level: only inside hills & mountains", R - 10, T + 9, Fonts.inter(Fonts.REGULAR, 11), c(0x8fa3bf));
        } else if (nether) {
            zone(u, "LAVA SEA · " + (d.seaLevel - 1), R - 10, Y.applyAsDouble(d.seaLevel) - 16, zf, 0xfdba74);
            u.text("BEDROCK", L + 10, Y.applyAsDouble(d.minY + 5) - 15, zf, c(0xa1a1aa, 0.9f));
            u.text("BEDROCK", L + 10, Y.applyAsDouble(d.maxY - 4) + 4, zf, c(0xa1a1aa, 0.9f));
        }

        // ---- Erze: jede Spalte eine Form, so breit wie es dort Erz gibt (jedes Erz an seiner besten Höhe voll breit)
        int n = ores.size();
        double colw = (R - L) / n, hw = Math.min(n > 3 ? 30 : 48, colw * 0.36);
        double sea = over ? Y.applyAsDouble(d.seaLevel) : Double.NaN;
        for (int i = 0; i < n; i++) {
            Ore o = ores.get(i);
            double[] cc = curve(d, o);
            double mx = 0;
            for (double v : cc) mx = Math.max(mx, v);
            double ccx = L + colw * (i + 0.5);
            Best bb = best(d, o, cc, null);
            cols.put(o, new Col(o, cc, bb, ccx, mx));
            boolean on = o == sel;
            Path2D p = new Path2D.Double();
            int first = -1, last = -1;
            for (int k = 0; k < cc.length; k++) if (cc[k] > mx * 0.004) {
                if (first < 0) first = k;
                last = k;
            }
            if (first < 0) continue;
            for (int k = first; k <= last; k++) {
                double px = ccx + hw * Math.pow(cc[k] / mx, 0.85) + 0.6, py = Y.applyAsDouble(d.minY + k + 0.5);
                if (k == first) p.moveTo(px, py);
                else p.lineTo(px, py);
            }
            for (int k = last; k >= first; k--) p.lineTo(ccx - hw * Math.pow(cc[k] / mx, 0.85) - 0.6, Y.applyAsDouble(d.minY + k + 0.5));
            p.closePath();
            u.g.clip(plot);
            if (over) {
                // über dem Meeresspiegel blasser: dort gibt es nur in Hügeln und Bergen Boden
                java.awt.Shape inPlot = u.g.getClip();
                u.g.clip(new Rectangle2D.Double(L, T, R - L, sea - T));
                u.g.setPaint(c(o.color, on ? 0.45f : 0.14f));
                u.g.fill(p);
                u.g.setClip(inPlot);
                u.g.clip(new Rectangle2D.Double(L, sea, R - L, B - sea + 2));
                u.g.setPaint(c(o.color, on ? 0.9f : 0.30f));
                u.g.fill(p);
                u.g.setClip(inPlot);
            } else {
                u.g.setPaint(c(o.color, on ? 0.9f : 0.30f));
                u.g.fill(p);
            }
            u.g.setPaint(c(on ? lighten(o.color) : o.color, on ? 1f : 0.55f));
            u.g.setStroke(new BasicStroke(on ? 1.5f : 1f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            u.g.draw(p);
            u.g.setClip(keepClip);
            // Biome mit viel mehr (z. B. Gold in den Badlands): gestrichelte Klammer neben der Spalte
            Set<Identifier> extra = o.extraBiomes();
            if (!extra.isEmpty() && !o.onlyExtra()) {
                int elo = Integer.MAX_VALUE, ehi = Integer.MIN_VALUE;
                for (Source src : o.sources) if (!src.common()) {
                    elo = Math.min(elo, src.lo());
                    ehi = Math.max(ehi, src.hi());
                }
                elo = Math.max(elo, d.minY);
                ehi = Math.min(ehi, d.maxY);
                if (ehi > elo) {
                    double bx = ccx + hw + 6, y1 = Y.applyAsDouble(ehi), y2 = Y.applyAsDouble(elo);
                    u.g.setPaint(c(o.color, 0.6f));
                    for (double yy = y1; yy < y2; yy += 6) u.g.fill(new Rectangle2D.Double(bx - 0.5, yy, 1, Math.min(3, y2 - yy)));
                    u.g.fill(new Rectangle2D.Double(bx - 4, y1 - 0.5, 4, 1));
                    u.g.fill(new Rectangle2D.Double(bx - 4, y2 - 0.5, 4, 1));
                    Font ef = Fonts.inter(Fonts.SEMIBOLD, 10.5f);
                    String nm = shortestBiome(extra) + ":";
                    if (bx + 6 + u.width(nm, ef) < R - 4) {
                        u.text(nm, bx + 6, (y1 + y2) / 2 - 14, ef, c(o.color, 0.85f));
                        u.text("lots more", bx + 6, (y1 + y2) / 2, Fonts.inter(Fonts.REGULAR, 10.5f), c(o.color, 0.85f));
                    }
                }
            }
        }
        // beste Höhe: Raute; beim gewählten Erz mit Beschriftung, wenn daneben Platz ist
        Font pf = Fonts.inter(Fonts.BOLD, 11.5f);
        for (Col col : cols.values()) {
            if (col.best().flat()) continue;
            boolean on = col.o() == sel;
            double byy = Y.applyAsDouble(col.best().y() + 0.5), r = on ? 5.5 : 4;
            Path2D dm = new Path2D.Double();
            dm.moveTo(col.cx(), byy - r);
            dm.lineTo(col.cx() + r, byy);
            dm.lineTo(col.cx(), byy + r);
            dm.lineTo(col.cx() - r, byy);
            dm.closePath();
            u.g.setPaint(c(on ? 0xffffff : 0x0d1117));
            u.g.fill(dm);
            u.g.setPaint(c(on ? 0x0d1117 : col.o().color));
            u.g.setStroke(new BasicStroke(1.5f));
            u.g.draw(dm);
            if (on) {
                String t = "Best · Y " + col.best().y();
                double tw = u.width(t, pf) + 20;
                int idx = ores.indexOf(col.o());
                double own = halfAt(col, col.best().y(), d, hw);
                double rightEnd = idx + 1 < n ? cols.get(ores.get(idx + 1)).cx() - halfAt(cols.get(ores.get(idx + 1)), col.best().y(), d, hw) - 6 : R - 4;
                double leftEnd = idx > 0 ? cols.get(ores.get(idx - 1)).cx() + halfAt(cols.get(ores.get(idx - 1)), col.best().y(), d, hw) + 6 : L + 4;
                double tx = Double.NaN;
                if (col.cx() + own + 10 + tw <= rightEnd) tx = col.cx() + own + 10;
                else if (col.cx() - own - 10 - tw >= leftEnd) tx = col.cx() - own - 10 - tw;
                if (!Double.isNaN(tx)) {
                    u.rr(tx, byy - 11, tw, 22, 11, c(0x0d1117));
                    u.strokeRr(tx, byy - 11, tw, 22, 11, c(col.o().color));
                    u.textMid(t, tx + 10, byy, pf, c(col.o().color));
                }
            }
        }

        // ---- Fahren über das Diagramm: Höhe ablesen, Klick hält sie fest
        String hov = u.f.hover;
        Integer hover = hov != null && hov.startsWith("orey:") ? Integer.valueOf(hov.substring(5)) : null;
        double span = Y.applyAsDouble(d.minY) - Y.applyAsDouble(d.maxY + 1);
        for (int yy = d.minY; yy <= d.maxY; ) {
            // gleich hohe Streifen auf dem Bildschirm: im gestauchten Teil mehr Blöcke je Streifen
            int step = 1;
            while (yy + step <= d.maxY && Y.applyAsDouble(yy) - Y.applyAsDouble(yy + step) < 3) step++;
            double y0 = Y.applyAsDouble(yy + step), y1 = Y.applyAsDouble(yy);
            u.hit("orey:" + yy, L, y0, R - L, y1 - y0, 0);
            yy += step;
        }
        if (span <= 0) span = 1;
        if (s.pin != null) {
            double py = Y.applyAsDouble(s.pin + 0.5);
            u.g.setPaint(c(TEXT_BRIGHT, 0.7f));
            u.g.fill(new Rectangle2D.Double(L, py - 0.75, R - L, 1.5));
        }
        if (hover != null) {
            double hy = Y.applyAsDouble(hover + 0.5);
            u.g.setPaint(c(0xffffff, 0.45f));
            u.g.fill(new Rectangle2D.Double(L, hy - 0.5, R - L, 1));
            Font hf = Fonts.inter(Fonts.BOLD, 11);
            String t = "Y " + hover;
            double tw = u.width(t, hf) + 14;
            u.rr(R - tw - 4, hy - 10, tw, 20, 10, c(0x0d1117, 0.92f));
            u.strokeRr(R - tw - 4, hy - 10, tw, 20, 10, c(0xffffff, 0.35f));
            u.textMid(t, R - tw + 3, hy, hf, c(TEXT_BRIGHT));
        }
        // eigene Höhe
        if (you != null && you >= d.minY && you <= d.maxY) {
            double yy = Y.applyAsDouble(you + 0.5);
            int sky = 0x7dd3fc;
            u.g.setPaint(c(sky));
            for (double xx = L; xx < R; xx += 9) u.g.fill(new Rectangle2D.Double(xx, yy - 0.75, Math.min(5, R - xx), 1.5));
            Font yf = Fonts.inter(Fonts.BOLD, 11.5f);
            String t = "You · Y " + you;
            double tw = u.width(t, yf) + 20;
            u.rr(x + 4, yy - 11, tw, 22, 11, c(0x0c4a6e));
            u.strokeRr(x + 4, yy - 11, tw, 22, 11, c(sky));
            u.textMid(t, x + 14, yy, yf, c(0xe0f2fe));
        }

        // ---- Beschriftung unter den Spalten (klickbar)
        double ly = B + 6;
        Font nf = Fonts.inter(Fonts.MEDIUM, 12), nfb = Fonts.inter(Fonts.BOLD, 12), sf = Fonts.inter(Fonts.SEMIBOLD, 11), tf = Fonts.inter(Fonts.SEMIBOLD, 10);
        for (Col col : cols.values()) {
            Ore o = col.o();
            boolean on = o == sel;
            String id = "ore:sel:" + o.key;
            float hp = u.hp(id);
            double bx = col.cx() - colw / 2 + 2, bw = colw - 4;
            if (on) {
                u.rr(bx, ly, bw, labelsH - 6, 10, c(o.color, 0.10f));
                u.strokeRr(bx, ly, bw, labelsH - 6, 10, c(o.color, 0.45f));
            } else if (hp > 0) u.rr(bx, ly, bw, labelsH - 6, 10, c(0xffffff, 0.05f * hp));
            String icon = o.icon != null ? o.icon : o.deep;
            if (icon != null) u.f.item(icon, col.cx() - 10, ly + 6, 20, null);
            String name = u.fit(o.name.replace(" Lazuli", ""), on ? nfb : nf, bw - 6);
            u.textMid(name, col.cx() - u.width(name, on ? nfb : nf) / 2, ly + 38, on ? nfb : nf, c(on ? TEXT_BRIGHT : SOFT));
            String sub = col.best().flat() ? "Y " + Math.max(d.minY, lowest(o, null)) + "–" + highest(o, d, null) : col.best().shortLabel();
            sub = u.fit(sub, sf, bw - 4);
            u.textMid(sub, col.cx() - u.width(sub, sf) / 2, ly + 53, sf, c(on ? o.color : MUTED));
            String tg = tag(d, o);
            if (tg != null) {
                tg = u.fit(tg, tf, bw - 4);
                u.textMid(tg, col.cx() - u.width(tg, tf) / 2, ly + 67, tf, c(0xfcd34d));
            }
            u.hit(id, bx, ly, bw, labelsH - 6, 10);
        }

        // ---- Leiste: was gibt es in dieser Höhe?
        int look = hover != null ? hover : s.pin != null ? s.pin : you != null ? you : cols.get(sel).best().y();
        String title = hover != null || s.pin != null ? "AT Y " + look : you != null ? "AT YOUR HEIGHT" : "AT ITS BEST HEIGHT";
        double sx = x + 12, sw = w - 24;
        u.rr(sx, stripY, sw, stripH, 12, c(0x7dd3fc, 0.06f));
        u.strokeRr(sx, stripY, sw, stripH, 12, c(0x7dd3fc, 0.18f));
        u.text(title, sx + 12, stripY + 12, Fonts.inter(Fonts.SEMIBOLD, 10.5f), c(MUTED));
        String zoneName = zoneAt(d, look);
        Font lf = Fonts.display(15);
        String yl = "Y " + look;
        u.text(yl, sx + 12, stripY + 28, lf, c(0xe0f2fe));
        if (zoneName != null) u.text(zoneName, sx + 18 + u.width(yl, lf), stripY + 31, Fonts.inter(Fonts.MEDIUM, 11.5f), c(MUTED));
        record Here(Col col, double rel) {}
        List<Here> here = new ArrayList<>();
        for (Col col : cols.values()) {
            int i = look - d.minY;
            if (i < 0 || i >= col.c().length || col.max() <= 0) continue;
            double rel = col.c()[i] / col.max();
            int bi = col.best().y() - d.minY;
            if (!col.best().flat() && bi >= 0 && bi < col.c().length && col.c()[bi] > 0) rel = Math.min(1, col.c()[i] / col.c()[bi]);
            if (rel > 0.04) here.add(new Here(col, rel));
        }
        here.sort((p, q) -> Double.compare(q.rel(), p.rel()));
        double hx = sx + 140, hwid = sx + sw - 10 - hx;
        int fit = Math.max(1, Math.min(5, (int) (hwid / 130)));
        if (here.isEmpty()) {
            u.textMid("No ore generates at this height.", hx, stripY + stripH / 2, Fonts.inter(Fonts.MEDIUM, 12), c(MUTED));
        } else {
            int k = Math.min(fit, here.size());
            double chipW = Math.min(210, (hwid - (k - 1) * 8) / k);
            Font cf = Fonts.inter(Fonts.SEMIBOLD, 11.5f), pcf = Fonts.inter(Fonts.BOLD, 11.5f);
            for (int i = 0; i < k; i++) {
                Here e = here.get(i);
                Ore o = e.col().o();
                double qx = hx + i * (chipW + 8), qy = stripY + 9, qh = stripH - 18;
                String id = "ore:sel:" + o.key + ":here";
                float hp = u.hp(id);
                u.rr(qx, qy, chipW, qh, 9, c(0xffffff, 0.04f + 0.04f * hp));
                String icon = o.icon != null ? o.icon : o.deep;
                if (icon != null) u.f.item(icon, qx + 8, qy + qh / 2 - 9, 18, null);
                int pct = (int) Math.round(e.rel() * 100);
                String ps = pct + "%";
                double tx = qx + 32, tr = qx + chipW - 8;
                u.textRight(ps, tr, qy + 6, pcf, c(SOFT));
                u.text(u.fit(o.name.replace(" Lazuli", ""), cf, tr - tx - u.width(ps, pcf) - 6), tx, qy + 6, cf, c(TEXT_BRIGHT));
                u.rr(tx, qy + qh - 11, tr - tx, 4, 2, c(0xffffff, 0.08f));
                u.rr(tx, qy + qh - 11, Math.max(4, (tr - tx) * e.rel()), 4, 2, c(o.color));
                u.hit(id, qx, qy, chipW, qh, 9);
            }
        }
        return look;
    }

    /** halbe Breite einer Spalte in dieser Höhe (wie gezeichnet) */
    private static double halfAt(Col col, int y, Dim d, double hw) {
        int i = y - d.minY;
        if (i < 0 || i >= col.c().length || col.max() <= 0) return 0;
        return hw * Math.pow(col.c()[i] / col.max(), 0.85) + 1;
    }

    private static int[] ticks(Dim d) {
        int span = d.maxY + 1 - d.minY, step = span <= 160 ? 16 : span <= 320 ? 32 : 64;
        List<Integer> t = new ArrayList<>();
        t.add(d.maxY);
        for (int v = (int) Math.ceil((d.maxY - 8) / (double) step) * step; v >= d.minY; v -= step) if (v < d.maxY - 8) t.add(v);
        int[] out = new int[t.size()];
        for (int i = 0; i < out.length; i++) out[i] = t.get(i);
        return out;
    }

    private static void hatch(Ui u, double x, double y, double w, double h) {
        if (h <= 0) return;
        java.awt.Shape keep = u.g.getClip();
        u.g.clip(new Rectangle2D.Double(x, y, w, h));
        u.g.setPaint(c(0x26272b));
        u.g.fill(new Rectangle2D.Double(x, y, w, h));
        u.g.setPaint(c(0x36373c));
        u.g.setStroke(new BasicStroke(2f));
        for (double xx = x - h; xx < x + w; xx += 6) u.g.draw(new java.awt.geom.Line2D.Double(xx, y + h, xx + h, y));
        u.g.setClip(keep);
    }

    private static void zone(Ui u, String t, double right, double y, Font f, int color) {
        u.textRight(t, right, y, f, c(color, 0.9f));
    }

    /** kurzer Hinweis unter der Spalte, wenn es das Erz nur in manchen Biomen gibt */
    private static String tag(Dim d, Ore o) {
        if (!o.onlyExtra()) return null;
        for (Identifier b : o.extraBiomes()) if (b.getPath().contains("peaks")) return "Mountains only";
        return "Some biomes only";
    }

    private static String shortestBiome(Set<Identifier> b) {
        String best = null;
        for (Identifier i : b) {
            String n = Names.biome(i);
            if (best == null || n.length() < best.length()) best = n;
        }
        return best == null ? "Some biomes" : best;
    }

    private static String zoneAt(Dim d, int y) {
        String p = d.id.getPath();
        if (y <= d.minY + 4) return "Bedrock";
        if (p.equals("overworld")) return y < 0 ? "Deepslate" : y < d.seaLevel ? "Stone" : "Hills & mountains";
        if (p.contains("nether")) return y >= d.maxY - 4 ? "Bedrock" : y < d.seaLevel ? "Lava sea level" : "Netherrack";
        return null;
    }

    // ------------------------------------------------------------------ rechte Spalte: das gewählte Erz

    /** Eingeklappte rechte Spalte: Erz und beste Höhe untereinander; Klick klappt sie wieder auf */
    /** Höhe der eingeklappten Spalte: endet direkt unter dem Pfeil */
    private static final double SLIM_H = 172;

    private static void sideSlim(Ui u, Dim d, Col col, double x, double y, double w, double fullH, float a) {
        // beim Einklappen schrumpft die Karte weich auf ihren Inhalt, beim Aufklappen wächst sie wieder
        double h = SLIM_H + (fullH - SLIM_H) * (1 - MeepediaView.smooth(a));
        card(u, x, y, w, h);
        Ore o = col.o();
        Best bb = col.best();
        double cx = x + w / 2;
        u.rr(cx - 20, y + 16, 40, 40, 10, c(Ui.mix(0x0d1117, o.color, 0.18f), a));
        String icon = o.icon != null ? o.icon : o.deep;
        if (icon != null && a > 0.5f) u.f.item(icon, cx - 14, y + 22, 28, null);
        Font lf = Fonts.inter(Fonts.SEMIBOLD, 10);
        String lbl = bb.flat() ? "ANY" : "BEST";
        u.text(lbl, cx - u.width(lbl, lf) / 2, y + 74, lf, c(MUTED, a));
        Font yf = Fonts.display(15);
        u.text("Y", cx - u.width("Y", yf) / 2, y + 90, yf, c(o.color, a));
        String v = bb.flat() ? Math.max(d.minY, lowest(o, null)) + "" : bb.label().replace("Y ", "");
        Font vf = Fonts.display(v.length() > 3 ? 15 : 19);
        u.text(v, cx - u.width(v, vf) / 2, y + 110, vf, c(o.color, a));
        String id = "ore:railclose";
        float hp = u.hp(id);
        if (hp > 0) u.rr(x, y, w, h, 16, c(0xffffff, 0.04f * hp));
        u.drawIcon("chevron-left", cx - 9, y + 140, 18, c(hp > 0 ? TEXT_BRIGHT : MUTED, a), 2f);
        u.hit(id, x, y, w, h, 16);
    }

    private static void side(Ui u, State s, Dim d, List<Ore> ores, Col col, int look, double x, double y, double w, double h) {
        card(u, x, y, w, h);
        u.hit("passive:oreside", x, y, w, h, 16);
        Ore o = col.o();
        double[] c = col.c();
        Best bb = col.best();
        double ix = x + 18, iw = w - 36;
        u.rr(ix, y + 16, 40, 40, 10, c(Ui.mix(0x0d1117, o.color, 0.18f)));
        String icon = o.icon != null ? o.icon : o.deep;
        if (icon != null) u.f.item(icon, ix + 6, y + 22, 28, null);
        u.text(u.fit(o.name, Fonts.display(18), iw - 52), ix + 52, y + 16, Fonts.display(18), c(TEXT_BRIGHT));
        String sub = d.name;
        if (o.icon != null && o.deep != null) sub = itemName(o.icon) + " · " + itemName(o.deep);
        u.text(u.fit(sub, Fonts.inter(Fonts.REGULAR, 11.5f), iw - 52), ix + 52, y + 40, Fonts.inter(Fonts.REGULAR, 11.5f), c(MUTED));

        // große Antwort: beste Höhe
        double ry = y + 74;
        u.text(bb.flat() ? "ANY HEIGHT" : "BEST HEIGHT", ix, ry, Fonts.inter(Fonts.SEMIBOLD, 10.5f), c(MUTED));
        String big = bb.flat() ? "Y " + Math.max(d.minY, lowest(o, null)) + "–" + highest(o, d, null) : bb.label();
        Font bf = Fonts.display(bb.flat() ? 30 : 40);
        u.text(u.fit(big, bf, iw), ix, ry + 14, bf, c(o.color));
        ry += bb.flat() ? 54 : 64;
        int peak = OreData.peak(c, d.minY);
        int[] good = goodAround(d, c, bb.y());
        boolean narrow = !bb.flat() && good[1] - good[0] <= 12 && peak <= bb.y() + 20;
        int dig = narrow ? bb.y() - 1 : bb.y();
        String why;
        if (bb.flat()) why = "Spread evenly: every height in this range is about as good.";
        else if (bb.y() == d.minY + 5 && peak < bb.y()) why = "Right above the bedrock. Lower means more, all the way down.";
        else if (bb.label().endsWith("+")) why = "The higher the better, inside hills and mountains.";
        else if (peak > bb.y() + 20) why = "Even more at Y " + peak + ", but up there it only exists inside mountains.";
        else if (narrow) why = "Dig at Y " + dig + ": a 2-high tunnel then covers Y " + dig + " and " + bb.y() + ".";
        else why = "Most of it sits around this height.";
        ry = wrap(u, why, ix, ry, iw, c(SOFT)) + 8;

        // kurze Fakten
        int lo = Math.max(d.minY, lowest(o, null)), hi = highest(o, d, null);
        ry = row(u, "Found", "Y " + lo + " to " + hi, ix, ry, iw);
        if (!bb.flat()) {
            int[] most = mostAround(d, c, bb.y());
            ry = row(u, "Most common", "Y " + most[0] + " to " + most[1], ix, ry, iw);
        }
        // Seltenheit im Vergleich zu den anderen Erzen dieser Dimension
        double tot = amount(o, c), mxTot = 0;
        for (Ore x2 : ores) mxTot = Math.max(mxTot, amount(x2, curve(d, x2)));
        double r = mxTot > 0 ? tot / mxTot : 0;
        int lvl = r >= 0.4 ? 5 : r >= 0.15 ? 4 : r >= 0.07 ? 3 : r >= 0.02 ? 2 : 1;
        String[] words = {"Very rare", "Rare", "Uncommon", "Common", "Very common"};
        rowLine(u, ry, ix, iw);
        u.text("Rarity", ix, ry + 9, Fonts.inter(Fonts.REGULAR, 12.5f), c(MUTED));
        Font vf = Fonts.inter(Fonts.BOLD, 12.5f);
        double wx = ix + iw - u.width(words[lvl - 1], vf);
        u.text(words[lvl - 1], wx, ry + 9, vf, c(TEXT_BRIGHT));
        for (int i = 0; i < 5; i++) u.rr(wx - 8 - (5 - i) * 17, ry + 15, 14, 6, 3, i < lvl ? c(o.color) : c(0xffffff, 0.12f));
        ry += 34;
        // in der Höhe, die gerade angezeigt wird
        int li = look - d.minY;
        double rel = 0;
        int bi = bb.y() - d.minY;
        if (li >= 0 && li < c.length && bi >= 0 && bi < c.length && c[bi] > 0) rel = Math.min(1, c[li] / c[bi]);
        int pct = (int) Math.round(rel * 100);
        Minecraft mc = Minecraft.getInstance();
        boolean mine = mc != null && mc.player != null && mc.player.getBlockY() == look && mc.level != null && mc.level.dimension().identifier().equals(d.id);
        rowLine(u, ry, ix, iw);
        u.text((mine ? "At your height · Y " : "At Y ") + look, ix, ry + 9, Fonts.inter(Fonts.REGULAR, 12.5f), c(MUTED));
        u.textRight(pct + "%", ix + iw, ry + 9, vf, c(TEXT_BRIGHT));
        u.rr(ix, ry + 31, iw, 5, 3, c(0xffffff, 0.08f));
        if (pct > 0) u.rr(ix, ry + 31, Math.max(5, iw * rel), 5, 3, c(o.color));
        ry += 46;

        // Tipp
        float air = 0, wsum = 0;
        for (Source src : o.sources) {
            if (!(src.common() || o.onlyExtra())) continue;
            air += src.airDiscard() * src.perChunk();
            wsum += src.perChunk();
        }
        air = wsum > 0 ? air / wsum : 0;
        StringBuilder tip = new StringBuilder();
        if (!bb.flat() && air >= 0.3f) tip.append("Strip mine at Y ").append(dig).append(" with 1×2 tunnels, 2 blocks apart. ");
        tip.append(air >= 0.95f ? "Never touches air, so you won't spot it in caves."
                : air >= 0.3f ? "Ore touching air is often skipped, so solid stone beats caves."
                : air > 0.05f ? "Sometimes removed next to air. Caves and tunnels both work."
                : "Also sits in cave walls: exploring caves works well.");
        if (o.key.contains("ancient_debris")) tip.append(" It survives explosions: beds or TNT clear the netherrack around it.");
        Set<Identifier> extra = o.extraBiomes();
        if (!extra.isEmpty()) tip.append(o.onlyExtra() ? " Only in " : " Much more in ").append(biomeList(extra, 3)).append(".");
        if (o.vein != null) tip.append(" Huge veins between Y ").append(o.vein.lo()).append(" and ").append(o.vein.hi()).append(".");
        double tipTop = ry, btnY = y + h - 14 - 36;
        // Höhe des Tipps vorher ausmessen, damit der Kasten passt
        java.awt.Shape keep = u.g.getClip();
        u.g.clip(new Rectangle2D.Double(0, 0, 0, 0));
        double tipEnd = wrap(u, tip.toString(), ix + 34, tipTop + 10, iw - 46, c(SOFT));
        u.g.setClip(keep);
        double tipH = Math.min(btnY - 10 - tipTop, tipEnd - tipTop + 8);
        if (tipH > 30) {
            u.rr(ix, tipTop, iw, tipH, 11, c(0xffffff, 0.04f));
            u.strokeRr(ix, tipTop, iw, tipH, 11, c(0xffffff, 0.07f));
            u.drawIcon("pickaxe", ix + 11, tipTop + 11, 15, c(o.color), 2f);
            u.g.clip(new Rectangle2D.Double(ix, tipTop, iw, tipH));
            wrap(u, tip.toString(), ix + 34, tipTop + 10, iw - 46, c(SOFT));
            u.g.setClip(keep);
        }
        u.button("go:item:" + icon, ix, btnY, iw, 36, "Open " + (o.icon != null ? itemName(o.icon) : o.name) + " page", Ui.Style.SECONDARY, "arrow-right");
    }

    private static double row(Ui u, String k, String v, double x, double y, double w) {
        rowLine(u, y, x, w);
        u.text(k, x, y + 9, Fonts.inter(Fonts.REGULAR, 12.5f), c(MUTED));
        u.textRight(v, x + w, y + 9, Fonts.inter(Fonts.BOLD, 12.5f), c(TEXT_BRIGHT));
        return y + 34;
    }

    private static void rowLine(Ui u, double y, double x, double w) {
        u.g.setPaint(c(0xffffff, 0.06f));
        u.g.fill(new Rectangle2D.Double(x, y, w, 1));
    }

    /** Bereich um die beste Höhe mit mindestens halb so viel Erz */
    private static int[] mostAround(Dim d, double[] c, int y) {
        int i = Math.max(0, Math.min(c.length - 1, y - d.minY));
        double lim = c[i] * 0.5;
        int a = i, b = i;
        while (a > 0 && c[a - 1] >= lim) a--;
        while (b < c.length - 1 && c[b + 1] >= lim) b++;
        return new int[]{d.minY + a, d.minY + b};
    }

    /** ungefähre Menge in der ganzen Welt; Erze aus wenigen Biomen zählen nur ihren Anteil */
    private static double amount(Ore o, double[] c) {
        double t = OreData.total(c);
        if (o.onlyExtra()) {
            double share = 0;
            for (Source s : o.sources) share = Math.max(share, s.share());
            t *= Math.max(0.05, share);
        }
        return t;
    }

    private static String itemName(String id) {
        String p = id.substring(id.indexOf(':') + 1);
        return Names.pretty(p);
    }

    /** Bis hierhin gibt es fast überall Boden (Hügel); darüber nur in Bergen. */
    static int hills(Dim d) {
        return d.seaLevel + 37;
    }

    /** beste Höhe; in der Oberwelt die beste bis Hügelhöhe, wenn es dort genug gibt; nie im Bedrock */
    static int bestY(Dim d, double[] c) {
        return bestY(d, c, true);
    }

    static int bestY(Dim d, double[] c, boolean underground) {
        int peak = OreData.peak(c, d.minY);
        int y = peak;
        if (underground && d.seaLevel != Integer.MIN_VALUE && peak > hills(d) && d.id.getPath().equals("overworld")) {
            int under = underPeak(d, c);
            if (under != Integer.MIN_VALUE && c[under - d.minY] >= c[peak - d.minY] * 0.15) y = under;
        }
        // ganz unten liegt Bedrock: die erste Höhe darüber, in der man graben kann
        if (y <= d.minY + 4 && c.length > 5 && c[5] > 0) y = d.minY + 5;
        return y;
    }

    /** Beschriftung der besten Höhe: „Y -59“, „Y 63+“ (je höher, desto mehr) oder bei gleichmäßiger Verteilung „Y 10–117“ */
    public record Best(int y, String label, String shortLabel, boolean flat) {}

    public static Best best(Dim d, Ore o, double[] c, Identifier biome) {
        if (OreData.total(c) <= 0) return new Best(Integer.MIN_VALUE, "—", "—", false);
        boolean common = usesCommon(o, biome);
        int y = bestY(d, c, common);
        int lo = Math.max(d.minY, lowest(o, biome)), hi = Math.min(d.maxY, highest(o, d, biome));
        int[] g = OreData.goodRange(c, d.minY, 0.9);
        if (hi > lo && g[1] - g[0] >= 0.5 * (hi - lo)) {
            String r = "Y " + g[0] + " to " + g[1];
            return new Best(y, r, "any", true);
        }
        int peak = OreData.peak(c, d.minY);
        if (common && d.seaLevel != Integer.MIN_VALUE && y == hills(d) && peak > y) return new Best(y, "Y " + y + "+", "Y " + y + "+", false);
        return new Best(y, "Y " + y, "Y " + y, false);
    }

    /** kommt das Erz hier (auch) aus Vorkommen, die es fast überall gibt? Sonst z. B. nur in Bergen – dann zählt die echte Spitze */
    public static boolean usesCommon(Ore o, Identifier biome) {
        for (Source s : o.sources) if (s.common() && (biome == null || s.biomes().isEmpty() || s.biomes().contains(biome))) return true;
        return false;
    }

    private static int underPeak(Dim d, double[] c) {
        int best = Integer.MIN_VALUE;
        double bv = 0;
        for (int y = d.minY; y <= Math.min(d.maxY, hills(d)); y++) if (c[y - d.minY] > bv + 1e-12) {
            bv = c[y - d.minY];
            best = y;
        }
        return best;
    }

    static String fmt(double v) {
        if (v >= 10) return Long.toString(Math.round(v));
        if (v >= 1) return String.format(Locale.ROOT, "%.1f", v);
        return String.format(Locale.ROOT, "%.2f", v);
    }



    private static int[] goodAround(Dim d, double[] c, int y) {
        int i = y - d.minY;
        double lim = c[i] * 0.8;
        int a = i, b = i;
        while (a > 0 && c[a - 1] >= lim) a--;
        while (b < c.length - 1 && c[b + 1] >= lim) b++;
        return new int[]{d.minY + a, d.minY + b};
    }

    static int lowest(Ore o, Identifier biome) {
        int lo = Integer.MAX_VALUE;
        for (Source s : o.sources) if (biome == null || s.biomes().isEmpty() || s.biomes().contains(biome)) lo = Math.min(lo, s.lo());
        return lo;
    }

    static int highest(Ore o, Dim d, Identifier biome) {
        int hi = Integer.MIN_VALUE;
        for (Source s : o.sources) if (biome == null || s.biomes().isEmpty() || s.biomes().contains(biome)) hi = Math.max(hi, s.hi());
        return Math.min(hi, d.maxY);
    }

    @SuppressWarnings("unused")
    private static double stat(Ui u, String k, String v, double x, double y, double w) {
        Font f = Fonts.inter(Fonts.REGULAR, 12.5f);
        u.text(k, x, y, f, c(MUTED));
        u.textRight(v, x + w, y, Fonts.inter(Fonts.SEMIBOLD, 12.5f), c(TEXT_BRIGHT));
        u.g.setPaint(c(0xffffff, 0.05f));
        u.g.fill(new Rectangle2D.Double(x, y + 22, w, 1));
        return y + 30;
    }

    private static double wrap(Ui u, String text, double x, double y, double w, java.awt.Paint p) {
        Font f = Fonts.inter(Fonts.REGULAR, 12.5f);
        String line = "";
        for (String word : text.split(" ")) {
            String t = line.isEmpty() ? word : line + " " + word;
            if (u.width(t, f) > w && !line.isEmpty()) {
                u.text(line, x, y, f, p);
                y += 18;
                line = word;
            } else line = t;
        }
        if (!line.isEmpty()) {
            u.text(line, x, y, f, p);
            y += 18;
        }
        return y;
    }

    static String biomeList(Set<Identifier> b, int max) {
        List<String> n = new ArrayList<>();
        for (Identifier i : b) n.add(Names.biome(i));
        java.util.Collections.sort(n);
        if (n.size() <= max) return String.join(", ", n);
        return String.join(", ", n.subList(0, max)) + " +" + (n.size() - max);
    }

    public static boolean action(MeepediaView.Model m, String id) {
        State s = m.ores;
        s.biomeOpen = false;
        if (id.startsWith("orey:")) {
            int y = Integer.parseInt(id.substring(5));
            s.pin = s.pin != null && s.pin == y ? null : y;
            return true;
        }
        if (!id.startsWith("ore:")) return false;
        String rest = id.substring(4);
        if (rest.startsWith("dim:")) {
            s.dim = rest.substring(4);
            s.fresh = true;
            s.sel = null;
            s.pin = null;
        } else if (rest.startsWith("sel:")) {
            String k = rest.substring(4);
            if (k.endsWith(":here")) k = k.substring(0, k.length() - 5);
            s.sel = k;
        }
        return true;
    }

    /** Mausrad: auf dieser Seite gibt es nichts zu scrollen */
    public static boolean scroll(MeepediaView.Model m, double vx, double vy, double amount) {
        return false;
    }
}
