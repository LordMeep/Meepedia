package de.lordmeep.meepedia;

import static de.lordmeep.meep.ui.Theme.*;
import static de.lordmeep.meep.ui.Ui.c;
import static de.lordmeep.meep.ui.Ui.lighten;

import java.awt.BasicStroke;
import java.awt.Font;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.lordmeep.meep.ui.Fonts;
import de.lordmeep.meep.ui.Theme;
import de.lordmeep.meep.ui.Ui;
import de.lordmeep.meepedia.data.Brewing;
import de.lordmeep.meepedia.data.Brewing.Family;
import de.lordmeep.meepedia.data.Brewing.Mix;
import de.lordmeep.meepedia.data.Brewing.Bottle;
import de.lordmeep.meepedia.data.Brewing.Step;
import de.lordmeep.meepedia.data.Names;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;

/**
 * Brauen: links eine schmale Liste aller Tränke (Helpful / Harmful / Base), rechts für den gewählten Trank jeder Schritt
 * als kleiner Braustand – Brennstoff, Zutat und die drei Flaschen danach. Darunter, was man aus dem fertigen Trank noch
 * machen kann (stärker, länger, Splash, Lingering, umkehren).
 */
public final class BrewView {
    private BrewView() {}

    public static final class State {
        public String sel;
        public double pageScroll, pageMax;
        /** rechte Kante der Liste: links davon scrollt das Mausrad die Liste, rechts die Seite */
        public double listRight = -1;

        public String key() {
            return sel + "|" + Math.round(pageScroll * 2);
        }
    }

    static final double LIST_W = 214, GAP = 20, ROW_H = 34, CARD_H = 200;

    // ------------------------------------------------------------------ Zeichnen

    public static void draw(Ui u, MeepediaView.Model m, double cx, double top, double cw, double vh) {
        Brewing b = m.index.brewing;
        State st = m.brew;
        List<Family> all = sorted(b);
        if (all.isEmpty()) {
            u.text("No brewing recipes found in your game's data.", cx, top + 10, Fonts.inter(Fonts.MEDIUM, 14), c(MUTED));
            return;
        }
        if (st.sel == null || !b.families.containsKey(st.sel)) st.sel = all.get(0).name;
        double bottom = vh - 16;
        list(u, m, all, cx, top, LIST_W, bottom - top);
        st.listRight = cx + LIST_W + GAP / 2;
        page(u, m, b, b.families.get(st.sel), cx + LIST_W + GAP, top, cw - LIST_W - GAP, bottom - top);
    }

    private static List<Family> sorted(Brewing b) {
        List<Family> l = new ArrayList<>(b.families.values());
        l.sort((x, y) -> shortName(x).compareToIgnoreCase(shortName(y)));
        return l;
    }

    // ---------- Liste links

    private static void list(Ui u, MeepediaView.Model m, List<Family> all, double x, double y, double w, double h) {
        Theme.Accent a = Theme.accent();
        u.rr(x, y, w, h, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, y, w, h, 16, c(0xffffff, 0.08f));
        u.hit("passive:brewlist", x, y, w, h, 16);
        u.textField("f:filter", x + 10, y + 10, w - 20, 36, m.filter, Fonts.inter(Fonts.MEDIUM, 13f), null, 0, 34);
        u.drawIcon("search", x + 21, y + 20, 15, c(MUTED), 2f);
        String q = m.filter == null ? "" : m.filter.text.trim().toLowerCase(Locale.ROOT);
        // Zeilen sammeln: Überschrift (fam == null) oder Trank
        record Row(String head, int count, Family fam) {}
        List<Row> rows = new ArrayList<>();
        for (String g : Brewing.GROUPS) {
            List<Family> in = new ArrayList<>();
            for (Family f : all) if (g.equals(f.group) && (q.isEmpty() || shortName(f).toLowerCase(Locale.ROOT).contains(q) || f.name.contains(q))) in.add(f);
            if (in.isEmpty()) continue;
            rows.add(new Row(g, in.size(), null));
            for (Family f : in) rows.add(new Row(null, 0, f));
        }
        double vy = y + 54, viewH = h - 60;
        Rectangle2D view = new Rectangle2D.Double(x, vy, w, viewH);
        double contentH = 0;
        for (Row r : rows) contentH += r.fam == null ? 30 : ROW_H;
        contentH += 6;
        m.listMax = Math.max(0, contentH - viewH);
        m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll));
        Shape keep = u.g.getClip();
        u.g.clip(view);
        double ry = vy - CommandsView.snap(u, m.listScroll);
        if (rows.isEmpty()) u.text("No potion matches.", x + 16, vy + 8, Fonts.inter(Fonts.MEDIUM, 13), c(MUTED));
        Font hf = Fonts.inter(Fonts.SEMIBOLD, 11), nf = Fonts.inter(Fonts.MEDIUM, 13.5f);
        for (Row r : rows) {
            if (r.fam == null) {
                double tw = u.text(r.head.toUpperCase(Locale.ROOT), x + 16, ry + 11, hf, c(DIM));
                u.text(String.valueOf(r.count), x + 16 + tw + 6, ry + 11, hf, c(DIM, 0.7f));
                ry += 30;
                continue;
            }
            if (ry + ROW_H >= vy && ry <= vy + viewH) {
                Family f = r.fam;
                String id = "brew:sel:" + f.name;
                boolean on = f.name.equals(m.brew.sel);
                float hp = u.hp(id);
                if (on || hp > 0) u.rr(x + 8, ry + 1, w - 18, ROW_H - 2, 9, on ? c(a.c1(), 0.18f + 0.06f * hp) : c(0xffffff, 0.05f * hp));
                if (on) u.rr(x + 8, ry + 9, 3, ROW_H - 18, 2, c(lighten(a.c1())));
                u.f.item(f.state().icon(), x + 18, ry + 8, 18, view);
                u.text(u.fit(shortName(f), nf, w - 66), x + 44, ry + 8, nf, c(on ? TEXT_BRIGHT : hp > 0 ? TEXT : SOFT));
                Rectangle2D hr = new Rectangle2D.Double(x + 8, ry + 1, w - 18, ROW_H - 2).createIntersection(view);
                if (hr.getHeight() > 0) u.hit(id, hr.getX(), hr.getY(), hr.getWidth(), hr.getHeight(), 9);
            }
            ry += ROW_H;
        }
        u.g.setClip(keep);
        // unten ausblenden, damit man sieht, dass es weitergeht
        if (m.listScroll < m.listMax - 1) u.rr(x + 1, vy + viewH - 28, w - 2, 28, 0, Ui.lg(0, vy + viewH - 28, 0, vy + viewH, Ui.alpha(0x0d1117, 0f), Ui.alpha(0x0d1117, 0.95f)));
        if (m.listMax > 0) u.scrollbar("list", x + w - 9, vy, viewH, contentH, m.listScroll, m.listMax, 4, false);
    }

    // ---------- Seite rechts

    private record Card(String num, String title, Item ingredient, boolean fuelStep, Bottle bottles, String label, String detail, boolean main, String click) {}

    private static void page(Ui u, MeepediaView.Model m, Brewing b, Family f, double x, double y, double w, double h) {
        State st = m.brew;
        st.pageScroll = u.scrollFor("brewpage", st.pageScroll);
        Rectangle2D view = new Rectangle2D.Double(x - 4, y, w + 8, h);
        Shape keep = u.g.getClip();
        u.g.clip(view);
        double y0 = y - CommandsView.snap(u, st.pageScroll);
        double cy = y0;

        // Kopf
        Potion p = Brewing.potion(f.root);
        int col = color(f.state());
        double hh = 110;
        u.rr(x, cy, w - 12, hh, 16, c(0x0d1117, 0.78f));
        u.strokeRr(x, cy, w - 12, hh, 16, c(0xffffff, 0.08f));
        u.rr(x + 18, cy + 18, 52, 52, 14, c(col, 0.16f));
        u.f.item(f.state().icon(), x + 26, cy + 26, 36, view);
        itemHit(u, f.state().icon(), x + 18, cy + 18, 52, view);
        u.text(u.fit(fullName(f.state()), Fonts.display(22), w - 120), x + 86, cy + 16, Fonts.display(22), c(TEXT_BRIGHT));
        u.text(u.fit(describe(p, 1f), Fonts.inter(Fonts.REGULAR, 13.5f), w - 120), x + 86, cy + 48, Fonts.inter(Fonts.REGULAR, 13.5f), c(MUTED));
        // „Needs“: alle Zutaten auf dem Weg, zum Anklicken
        Set<Item> needs = new LinkedHashSet<>();
        for (Step s : f.path) needs.add(s.mix().reagents().get(0));
        double nx = x + 86;
        Font chf = Fonts.inter(Fonts.MEDIUM, 12.5f);
        if (!needs.isEmpty()) nx += u.text("Needs", nx, cy + 78, Fonts.inter(Fonts.SEMIBOLD, 12f), c(DIM)) + 10;
        for (Item it : needs) {
            String name = Names.item(it), id = "go:item:" + Names.id(it);
            double cwid = u.width(name, chf) + 40;
            if (nx + cwid > x + w - 24) break;
            float hp = u.hp(id);
            u.rr(nx, cy + 72, cwid, 26, 13, c(0xffffff, 0.06f + 0.06f * hp));
            u.f.item(Names.id(it), nx + 6, cy + 76, 18, view);
            u.text(name, nx + 30, cy + 78, chf, c(hp > 0 ? TEXT_BRIGHT : SOFT));
            u.hit(id, nx, cy + 72, cwid, 26, 13);
            nx += cwid + 8;
        }
        cy += hh + 22;

        // Schritt für Schritt
        List<Card> steps = stepCards(b, f.path);
        u.text("STEP BY STEP", x, cy, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(DIM));
        cy += 22;
        cy = grid(u, steps, x, cy, w - 12, view);

        // Mehr daraus machen
        List<Card> more = new ArrayList<>();
        int n = f.path.size() + 2;
        Bottle done = f.state();
        int letter = 0;
        List<Mix> outs = b.from(done);
        List<Mix> same = new ArrayList<>();
        for (Mix mx : outs) if (mx.out() == done.item()) same.add(mx);
        for (Mix mx : same) {
            Bottle to = new Bottle(mx.out(), mx.outPotion());
            Potion tp = Brewing.potion(mx.outPotion());
            boolean other = tp != null && p != null && !tp.name().equals(p.name());
            String num = same.size() > 1 ? n + String.valueOf((char) ('a' + letter++)) : String.valueOf(n);
            more.add(new Card(num, "+ " + Names.item(mx.reagents().get(0)), mx.reagents().get(0), false, to, shortLabel(to), other ? "turns into" : detail(to), false,
                    other ? "brew:sel:" + tp.name() : null));
        }
        if (!same.isEmpty()) n++;
        // Splash und Lingering
        Bottle splash = null;
        for (Mix mx : outs) {
            if (mx.out() == done.item()) continue;
            splash = new Bottle(mx.out(), mx.outPotion());
            more.add(new Card(String.valueOf(n++), "+ " + Names.item(mx.reagents().get(0)), mx.reagents().get(0), false, splash, typeLabel(mx.out()), "throwable", false, null));
            break;
        }
        if (splash != null) {
            for (Mix mx : b.from(splash)) {
                if (mx.out() == splash.item()) continue;
                Bottle lin = new Bottle(mx.out(), mx.outPotion());
                more.add(new Card(String.valueOf(n++), "+ " + Names.item(mx.reagents().get(0)), mx.reagents().get(0), false, lin, typeLabel(mx.out()), "leaves a cloud", false, null));
                break;
            }
        }
        if (!more.isEmpty()) {
            cy += 6;
            boolean upgrade = false;
            for (Card cd : more) if (cd.click == null) upgrade = true;
            double tw = u.text(upgrade ? "MAKE IT BETTER" : "TURN IT INTO", x, cy, Fonts.inter(Fonts.SEMIBOLD, 11.5f), c(DIM));
            u.text("optional · put the finished potion back in", x + tw + 10, cy, Fonts.inter(Fonts.REGULAR, 11.5f), c(DIM, 0.8f));
            cy += 22;
            cy = grid(u, more, x, cy, w - 12, view);
        }
        u.g.setClip(keep);
        double contentH = cy - y0;
        st.pageMax = Math.max(0, contentH - h);
        st.pageScroll = Math.max(0, Math.min(st.pageMax, st.pageScroll));
        if (st.pageMax > 0) u.scrollbar("brewpage", x + w - 4, y, h, contentH, st.pageScroll, st.pageMax, 4, false);
    }

    /** Brennstoff + Wasser, dann jede Zutat bis zum Ziel (die letzte Karte hervorgehoben) */
    private static List<Card> stepCards(Brewing b, List<Step> path) {
        Item fuel = fuel(b);
        List<Card> steps = new ArrayList<>();
        steps.add(new Card("1", Names.item(fuel) + " as fuel", null, true, new Bottle(Items.POTION, Brewing.WATER), waterName() + " \u00d73",
                "fill at any water", false, null));
        for (int i = 0; i < path.size(); i++) {
            Step s = path.get(i);
            boolean last = i == path.size() - 1;
            steps.add(new Card(String.valueOf(i + 2), "+ " + Names.item(s.mix().reagents().get(0)), s.mix().reagents().get(0), false, s.to(), shortLabel(s.to()),
                    detail(s.to()), last, null));
        }
        return steps;
    }

    /** Auf einer Trank-Seite: die Brau-Schritte als Karten. Liefert die Unterkante. */
    public static double articleSteps(Ui u, de.lordmeep.meepedia.data.MeepediaIndex idx, Bottle target, double x, double y, double w, Rectangle2D view) {
        List<Step> path = idx.brewing.path(target);
        if (path.isEmpty()) return y;
        return grid(u, stepCards(idx.brewing, path), x, y, w, view) - 8;
    }

    /** Karten in Reihen (3 nebeneinander, schmal 2); liefert die Unterkante */
    private static double grid(Ui u, List<Card> cards, double x, double y, double w, Rectangle2D view) {
        int cols = w >= 640 ? 3 : 2;
        double gap = 14, cwid = (w - gap * (cols - 1)) / cols;
        for (int i = 0; i < cards.size(); i++) {
            double cx = x + (i % cols) * (cwid + gap), cy = y + (i / cols) * (CARD_H + gap);
            if (cy + CARD_H >= view.getY() && cy <= view.getMaxY()) card(u, cards.get(i), cx, cy, cwid, view);
        }
        int rows = (cards.size() + cols - 1) / cols;
        return y + rows * (CARD_H + gap) + 8;
    }

    private static void card(Ui u, Card k, double x, double y, double w, Rectangle2D view) {
        Theme.Accent a = Theme.accent();
        int col = k.bottles == null ? 0x60a5fa : color(k.bottles);
        float hp = k.click != null ? u.hp(k.click) : 0f;
        u.rr(x, y, w, CARD_H, 16, k.main ? c(Ui.mix(0x0d1117, col, 0.10f), 0.85f) : c(0x0d1117, 0.78f + 0.08f * hp));
        u.strokeRr(x, y, w, CARD_H, 16, k.main ? c(col, 0.35f) : c(0xffffff, 0.08f + 0.10f * hp));
        if (k.click != null) {
            Rectangle2D r = new Rectangle2D.Double(x, y, w, CARD_H).createIntersection(view);
            if (r.getHeight() > 0) u.hit(k.click, r.getX(), r.getY(), r.getWidth(), r.getHeight(), 16);
        }
        // Nummer + Titel
        Font nf = Fonts.inter(Fonts.BOLD, 12);
        double bw = Math.max(24, u.width(k.num, nf) + 12);
        u.rr(x + 12, y + 12, bw, 24, 12, c(0xffffff, 0.08f));
        u.text(k.num, x + 12 + bw / 2 - u.width(k.num, nf) / 2, y + 17, nf, c(TEXT_BRIGHT));
        Font tf = Fonts.inter(Fonts.SEMIBOLD, 13.5f);
        u.text(u.fit(k.title, tf, w - bw - 34), x + 22 + bw, y + 16, tf, c(TEXT_BRIGHT));
        // Braustand
        double sh = 116, sw = Math.min(w - 32, 190);
        stand(u, x + w / 2 - sw / 2, y + 46, sw, sh, k, a, view);
        // Ergebnis
        double ry = y + CARD_H - 34;
        u.drawIcon("arrow-right", x + 14, ry + 4, 14, c(DIM), 2f);
        if (k.bottles != null) u.f.item(k.bottles.icon(), x + 34, ry, 20, view);
        Font lf = Fonts.inter(Fonts.SEMIBOLD, 13);
        String det = k.detail == null ? "" : k.detail;
        Font df = Fonts.inter(Fonts.REGULAR, 12);
        // der Name geht vor: der Zusatz rechts nur, wenn beides passt
        double lw = u.width(k.label, lf), dw = det.isEmpty() ? 0 : u.width(det, df) + 10;
        if (60 + lw + dw > w - 14) det = "";
        u.text(u.fit(k.label, lf, w - 74), x + 60, ry + 3, lf, c(TEXT_BRIGHT));
        if (!det.isEmpty()) u.textRight(det, x + w - 14, ry + 4, df, c(k.click != null ? lighten(a.c1()) : MUTED));
        if (k.bottles != null) itemHit(u, k.bottles.icon(), x + 32, ry - 2, 24, view);
    }

    /** Ein gezeichneter Braustand: Brennstoff, Zutat, Stiel, drei Flaschen. Der Ring zeigt, was man in diesem Schritt hinlegt. */
    private static void stand(Ui u, double x, double y, double w, double h, Card k, Theme.Accent a, Rectangle2D view) {
        u.rr(x, y, w, h, 14, c(0x000000, 0.22f));
        u.strokeRr(x, y, w, h, 14, c(0xffffff, 0.07f));
        double s = h / 112.0, mid = x + w / 2, slot = 30 * s;
        double fx = mid - 40 * s, iy = y + 10 * s;
        // Stiel und Arme
        Stroke ks = u.g.getStroke();
        u.g.setStroke(new BasicStroke((float) (2.2 * s), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        u.g.setPaint(c(0xffffff, 0.22f));
        double jy = y + 58 * s, by = y + 76 * s;
        u.g.draw(new Line2D.Double(mid, iy + slot, mid, jy));
        for (int i = -1; i <= 1; i++) u.g.draw(new Line2D.Double(mid, jy, mid + i * 36 * s, by));
        u.g.setStroke(ks);
        u.rr(mid - 3.5 * s, jy - 3.5 * s, 7 * s, 7 * s, 3.5 * s, c(0xffffff, 0.35f));
        // Brennstoff
        slot(u, fx - slot / 2, iy, slot, k.fuelStep, a);
        u.f.item(fuelId(k), fx - slot / 2 + 5 * s, iy + 5 * s, slot - 10 * s, view);
        itemHit(u, net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(Identifier.parse(fuelId(k))), fx - slot / 2, iy, slot, view);
        // Zutat
        slot(u, mid - slot / 2, iy, slot, !k.fuelStep, a);
        if (k.ingredient != null) {
            u.f.item(Names.id(k.ingredient), mid - slot / 2 + 5 * s, iy + 5 * s, slot - 10 * s, view);
            itemHit(u, k.ingredient, mid - slot / 2, iy, slot, view);
        }
        // Flaschen
        double bs = 26 * s;
        for (int i = -1; i <= 1; i++) {
            double bx = mid + i * 36 * s - bs / 2, byy = by;
            if (k.bottles != null) {
                u.f.item(k.bottles.icon(), bx, byy, bs, view);
                itemHit(u, k.bottles.icon(), bx, byy, bs, view);
            }
        }
    }

    /** Klick auf ein gezeichnetes Item: seine Meepedia-Seite */
    private static void itemHit(Ui u, Item it, double x, double y, double s, Rectangle2D view) {
        if (it != null) itemHit(u, Names.id(it), x, y, s, view);
    }

    /** id darf ein Trank sein („minecraft:potion#minecraft:strength“): dann seine eigene Seite */
    private static void itemHit(Ui u, String id, double x, double y, double s, Rectangle2D view) {
        Rectangle2D r = new Rectangle2D.Double(x, y, s, s).createIntersection(view);
        if (r.getWidth() > 0 && r.getHeight() > 0) u.hit("go:item:" + id, r.getX(), r.getY(), r.getWidth(), r.getHeight(), 6);
    }

    private static String fuelItem = "minecraft:blaze_powder";

    private static String fuelId(Card k) {
        return fuelItem;
    }

    private static void slot(Ui u, double x, double y, double s, boolean ring, Theme.Accent a) {
        u.rr(x, y, s, s, 7, c(0x000000, 0.30f));
        u.strokeRr(x, y, s, s, 7, c(0xffffff, 0.10f));
        if (ring) {
            u.rr(x - 3, y - 3, s + 6, s + 6, 9, c(lighten(a.c1()), 0.12f));
            Stroke ks = u.g.getStroke();
            u.g.setStroke(new BasicStroke(2f));
            u.g.setPaint(c(lighten(a.c1()), 0.95f));
            u.g.draw(new java.awt.geom.RoundRectangle2D.Double(x - 2, y - 2, s + 4, s + 4, 16, 16));
            u.g.setStroke(ks);
        }
    }

    // ------------------------------------------------------------------ Mausrad

    public static boolean scroll(MeepediaView.Model m, double vx, double vy, double amount) {
        if (m.brew.listRight < 0) return false;
        if (vx < m.brew.listRight) {
            m.listScroll = Math.max(0, Math.min(m.listMax, m.listScroll - amount * 60));
            return true;
        }
        m.brew.pageScroll = Math.max(0, Math.min(m.brew.pageMax, m.brew.pageScroll - amount * 70));
        return true;
    }

    public static boolean action(MeepediaView.Model m, String id) {
        if (!id.startsWith("brew:sel:")) return false;
        String n = id.substring(9);
        if (!n.equals(m.brew.sel)) {
            m.brew.sel = n;
            m.brew.pageScroll = 0;
        }
        return true;
    }

    // ------------------------------------------------------------------ Texte

    private static Item fuel(Brewing b) {
        Item f = b.fuels.contains(Items.BLAZE_POWDER) || b.fuels.isEmpty() ? Items.BLAZE_POWDER : b.fuels.get(0);
        fuelItem = Names.id(f);
        return f;
    }

    private static final Map<String, String> NAMES = new HashMap<>();

    private static String tr(String key, String fallback) {
        try {
            String s = Component.translatable(key).getString();
            if (!s.equals(key) && !s.isBlank()) return s;
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static String waterName() {
        return tr("item.minecraft.potion.effect.water", "Water Bottle");
    }

    /** „Potion of Strength“, „Splash Potion of Strength“, „Awkward Potion“ */
    public static String fullName(Bottle s) {
        return NAMES.computeIfAbsent(s.icon(), k -> {
            Potion p = Brewing.potion(s.potion());
            String base = p == null ? s.potion().getPath() : p.name();
            String type = BuiltInRegistries.ITEM.getKey(s.item()).getPath();
            String pretty = Names.pretty(base);
            String fb = switch (base) {
                case "water" -> type.equals("potion") ? "Water Bottle" : Names.pretty(type).replace(" Potion", "") + " Water Bottle";
                case "awkward", "mundane", "thick" -> (type.equals("potion") ? "" : Names.pretty(type).replace(" Potion", "") + " ") + pretty + " Potion";
                default -> Names.pretty(type) + " of " + pretty;
            };
            return tr(s.item().getDescriptionId() + ".effect." + base, fb);
        });
    }

    /** Seitentitel: „Potion of Strength II“, „Potion of Strength (8:00)“ – das Spiel nennt alle drei gleich */
    public static String pageTitle(Bottle s) {
        String n = fullName(s);
        Potion p = Brewing.potion(s.potion());
        if (p == null || p.getEffects().isEmpty()) return n;
        int amp = p.getEffects().get(0).getAmplifier();
        if (amp > 0) return n + " " + roman(amp + 1);
        if (s.potion().getPath().startsWith("long_")) return n + " (" + duration(p, scale(s.item())) + ")";
        return n;
    }

    public static float durationScale(Item it) {
        return scale(it);
    }

    public static String effectName(MobEffectInstance e) {
        int lv = e.getAmplifier() + 1;
        var key = BuiltInRegistries.MOB_EFFECT.getKey(e.getEffect().value());
        return tr(e.getEffect().value().getDescriptionId(), key == null ? "?" : Names.pretty(key.getPath())) + (lv > 1 ? " " + roman(lv) : "");
    }

    public static String effectDuration(MobEffectInstance e, float scale) {
        if (e.getEffect().value().isInstantaneous()) return "instant";
        int sec = Math.round(e.getDuration() * scale / 20f);
        return sec / 60 + ":" + String.format(Locale.ROOT, "%02d", sec % 60);
    }

    /** „Strength“ statt „Potion of Strength“ (die Liste ist ohnehin nur Tränke) */
    static String shortName(Family f) {
        return strip(fullName(f.state()));
    }

    /** Ergebnis einer Karte: „Strength II“, „Awkward Potion“, „Splash Potion“ */
    private static String shortLabel(Bottle s) {
        String n = fullName(s);
        if (s.item() == Items.POTION) n = strip(n);
        Potion p = Brewing.potion(s.potion());
        if (p != null && !p.getEffects().isEmpty()) {
            int amp = p.getEffects().get(0).getAmplifier();
            if (amp > 0) n += " " + roman(amp + 1);
        }
        return n;
    }

    /** „Potion of the Turtle Master“ → „Turtle Master“ (nur Englisch, sonst bleibt der volle Name) */
    private static String strip(String n) {
        if (n.startsWith("Potion of ")) n = n.substring(10);
        if (n.startsWith("the ")) n = Character.toUpperCase(n.charAt(4)) + n.substring(5);
        return n;
    }

    private static String typeLabel(Item it) {
        return tr(it.getDescriptionId(), Names.pretty(BuiltInRegistries.ITEM.getKey(it).getPath()));
    }

    private static String detail(Bottle s) {
        Potion p = Brewing.potion(s.potion());
        if (p == null) return "";
        if (p.getEffects().isEmpty()) return s.potion().getPath().equals("awkward") ? "base for most" : "no effect";
        return duration(p, scale(s.item()));
    }

    private static float scale(Item it) {
        try {
            var idx = de.lordmeep.meepedia.data.MeepediaIndex.current();
            Float f = idx != null ? idx.components(it).get(DataComponents.POTION_DURATION_SCALE) : null;
            return f == null ? 1f : f;
        } catch (Throwable t) {
            return 1f;
        }
    }

    private static String duration(Potion p, float scale) {
        for (MobEffectInstance e : p.getEffects()) {
            if (e.getEffect().value().isInstantaneous()) continue;
            int sec = Math.round(e.getDuration() * scale / 20f);
            return sec / 60 + ":" + String.format(Locale.ROOT, "%02d", sec % 60);
        }
        return "instant";
    }

    /** Was der Trank tut, in einem Satz, plus Dauer */
    public static String describe(Potion p, float scale) {
        if (p == null) return "";
        if (p.getEffects().isEmpty())
            return p.name().equals("awkward") ? "No effect · the base for almost every potion" : "No effect · only useful as a base for Weakness";
        List<String> parts = new ArrayList<>();
        for (MobEffectInstance e : p.getEffects()) parts.add(effectText(e));
        String d = duration(p, scale);
        return String.join(" and ", parts) + (d.equals("instant") ? " · instant" : " · lasts " + d);
    }

    private static String effectText(MobEffectInstance e) {
        int a = e.getAmplifier(), lv = a + 1;
        String id = BuiltInRegistries.MOB_EFFECT.getKey(e.getEffect().value()) == null ? "" : BuiltInRegistries.MOB_EFFECT.getKey(e.getEffect().value()).getPath();
        return switch (id) {
            case "strength" -> "+" + 3 * lv + " damage with every melee hit";
            case "weakness" -> "−" + 4 * lv + " damage with every melee hit";
            case "speed" -> "Walk " + 20 * lv + "% faster";
            case "slowness" -> "Walk " + Math.min(100, 15 * lv) + "% slower";
            case "jump_boost" -> "Jump " + (lv == 1 ? "about 1½" : "about 2½") + " blocks high, less fall damage";
            case "instant_health" -> "Heals " + hearts(4 << a);
            case "instant_damage" -> "Deals " + hearts(6 << a);
            case "regeneration" -> "Heals half a heart every " + secs(Math.max(1, 50 >> a));
            case "poison" -> "Takes half a heart every " + secs(Math.max(1, 25 >> a)) + ", never kills";
            case "fire_resistance" -> "Immune to fire and lava";
            case "water_breathing" -> "Breathe underwater";
            case "night_vision" -> "See clearly in the dark";
            case "invisibility" -> "Mobs can barely see you (armor still shows)";
            case "slow_falling" -> "Fall gently, no fall damage";
            case "resistance" -> "Take " + Math.min(100, 20 * lv) + "% less damage";
            case "luck" -> "Better loot from chests and fishing";
            case "wind_charged" -> "Bursts like a wind charge when you die";
            case "weaving" -> "Leaves cobwebs when you die";
            case "oozing" -> "Drops 2 slimes when you die";
            case "infested" -> "Silverfish may crawl out when you're hit";
            default -> tr(e.getEffect().value().getDescriptionId(), Names.pretty(id)) + (lv > 1 ? " " + roman(lv) : "");
        };
    }

    private static String hearts(int hp) {
        double h = hp / 2.0;
        return (h == Math.floor(h) ? String.valueOf((int) h) : String.valueOf(h)) + (h == 1 ? " heart" : " hearts");
    }

    private static String secs(int ticks) {
        double s = ticks / 20.0;
        return (s == Math.floor(s) ? String.valueOf((int) s) : String.format(Locale.ROOT, "%.1f", s)) + " s";
    }

    private static String roman(int n) {
        return switch (n) {
            case 1 -> "I";
            case 2 -> "II";
            case 3 -> "III";
            case 4 -> "IV";
            case 5 -> "V";
            default -> String.valueOf(n);
        };
    }

    /** Farbe eines Tranks (für Karten) */
    static int color(Bottle s) {
        try {
            Potion p = Brewing.potion(s.potion());
            if (p == null || p.getEffects().isEmpty()) return 0x60a5fa;
            var h = BuiltInRegistries.POTION.wrapAsHolder(p);
            return new PotionContents(h).getColor() & 0xffffff;
        } catch (Throwable t) {
            return 0x60a5fa;
        }
    }
}
