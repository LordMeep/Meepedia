package de.lordmeep.meepedia.page;

import java.util.ArrayList;
import java.util.List;

import de.lordmeep.meepedia.BrewView;
import de.lordmeep.meepedia.data.Brewing;
import de.lordmeep.meepedia.data.Brewing.Bottle;
import de.lordmeep.meepedia.data.Brewing.Mix;
import de.lordmeep.meepedia.data.MeepediaIndex;
import de.lordmeep.meepedia.data.Names;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;

/** Eine eigene Seite für jeden Trank (Potion, Splash, Lingering, Tipped Arrow – jeweils mit jedem Trank). */
public final class PotionPages {
    private PotionPages() {}

    /** Diese Items haben je Trank eine eigene Seite */
    public static boolean holdsPotions(Item it) {
        return it == Items.POTION || it == Items.SPLASH_POTION || it == Items.LINGERING_POTION || it == Items.TIPPED_ARROW;
    }

    /** Alle Tränke in der Reihenfolge des Spiels (ohne Wasser bei Pfeilen) */
    public static List<Identifier> potions(Item it) {
        List<Identifier> l = new ArrayList<>();
        for (Potion p : BuiltInRegistries.POTION) {
            Identifier id = BuiltInRegistries.POTION.getKey(p);
            if (id == null) continue;
            if (it == Items.TIPPED_ARROW && p.getEffects().isEmpty() && !id.getPath().equals("water")) continue;
            l.add(id);
        }
        return l;
    }

    public static Page build(MeepediaIndex idx, Item item, Identifier pid) {
        Potion p = Brewing.potion(pid);
        if (p == null) return null;
        Bottle b = new Bottle(item, pid);
        Page pg = new Page(item);
        pg.id = b.icon();
        pg.key = "item:" + b.icon();
        pg.iconId = b.icon();
        pg.title = BrewView.pageTitle(b);
        pg.icon = "flask";
        boolean water = pid.getPath().equals("water");
        String type = item == Items.SPLASH_POTION ? "Splash potion" : item == Items.LINGERING_POTION ? "Lingering potion" : item == Items.TIPPED_ARROW ? "Tipped arrow" : "Potion";
        pg.chips.add(type);
        if (!p.getEffects().isEmpty()) {
            boolean good = false;
            for (MobEffectInstance e : p.getEffects()) if (e.getEffect().value().getCategory() == MobEffectCategory.BENEFICIAL) good = true;
            pg.chips.add(good ? "Helpful" : "Harmful");
        }
        float sc = BrewView.durationScale(item);

        // ---------- Einleitung
        String what = water ? "A bottle of water – where every potion starts."
                : p.getEffects().isEmpty() ? BrewView.describe(p, sc) + "."
                : BrewView.describe(p, sc).replace(" · lasts ", ", for ").replace(" · instant", "") + ".";
        String how = item == Items.SPLASH_POTION ? " Throw it: everyone it splashes gets the effect."
                : item == Items.LINGERING_POTION ? " Throw it: it leaves a cloud, and everyone who walks through gets the effect."
                : item == Items.TIPPED_ARROW ? " Shoot it with a bow or crossbow: whatever it hits gets the effect."
                : water ? "" : " Drink it to get the effect.";
        pg.lead = what + how;

        // ---------- Infobox
        for (MobEffectInstance e : p.getEffects()) pg.props.add(new String[]{BrewView.effectName(e), BrewView.effectDuration(e, sc)});
        int stack = item == Items.TIPPED_ARROW ? 64 : 1;
        pg.props.add(new String[]{"Stackable", stack > 1 ? "Yes (" + stack + ")" : "No"});
        pg.props.add(new String[]{"ID", pid.getPath()});

        int n = 0;
        // ---------- Brauen
        List<Brewing.Step> path = idx.brewing.path(b);
        if (water && item == Items.POTION) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Obtaining", 0);
            s.blocks.add(new Page.Para("Use a [[minecraft:glass_bottle|glass bottle]] on any water, or take it out of a water-filled [[minecraft:cauldron|cauldron]]."));
            pg.sections.add(s);
        } else if (!path.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Brewing", 0);
            s.blocks.add(new Page.Para("Takes " + path.size() + (path.size() == 1 ? " step" : " steps") + " at a [[minecraft:brewing_stand|brewing stand]], one ingredient after the other:"));
            s.blocks.add(new Page.Brew(b));
            if (idx.brewing.families.containsKey(p.name())) {
                List<String[]> ch = new ArrayList<>();
                ch.add(new String[]{"Open in Brewing", "brewing:" + p.name()});
                s.blocks.add(new Page.Chips(ch));
            }
            pg.sections.add(s);
        }
        if (item == Items.TIPPED_ARROW) {
            Bottle lin = new Bottle(Items.LINGERING_POTION, pid);
            Page.Section s = new Page.Section(Integer.toString(++n), "Crafting", 0);
            s.blocks.add(new Page.Para("Put a [[" + lin.icon() + "|" + BrewView.pageTitle(lin) + "]] in the middle of a crafting table and 8 [[minecraft:arrow|arrows]] around it. You get 8 of them."));
            pg.sections.add(s);
        }

        // ---------- Weiterbrauen
        List<String[]> next = new ArrayList<>();
        for (Mix m : idx.brewing.from(b)) {
            Bottle to = new Bottle(m.out(), m.outPotion());
            next.add(new String[]{to.icon(), BrewView.pageTitle(to) + "  ·  + " + Names.item(m.reagents().get(0))});
        }
        if (item == Items.LINGERING_POTION && !p.getEffects().isEmpty()) {
            Bottle t = new Bottle(Items.TIPPED_ARROW, pid);
            next.add(new String[]{t.icon(), BrewView.pageTitle(t) + "  ·  with 8 arrows"});
        }
        if (!next.isEmpty()) {
            Page.Section s = new Page.Section(Integer.toString(++n), "Turn it into", 0);
            s.blocks.add(new Page.Para(item == Items.TIPPED_ARROW ? "" : "Put it back in the brewing stand with another ingredient:"));
            s.blocks.add(new Page.ItemChips(next, 0));
            pg.sections.add(s);
        }
        return pg;
    }
}
