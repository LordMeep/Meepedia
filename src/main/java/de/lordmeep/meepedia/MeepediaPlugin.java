package de.lordmeep.meepedia;

import de.lordmeep.meep.api.MeepCompanions;
import de.lordmeep.meep.api.MeepOSPlugin;

/** Meldet Meepedia bei MeepOS an: Eintrag im Hauptmenü und im Pausemenü. */
public class MeepediaPlugin implements MeepOSPlugin {
    @Override
    public void register(MeepCompanions companions) {
        companions.add(Meepedia.ID, "Meepedia", "book", MeepediaScreen::new);
        // Item-Seiten für MeepOS (z. B. Rechtsklick auf ein Item in Meep Notes)
        companions.itemPages((parent, id, section) -> {
            var key = net.minecraft.resources.Identifier.tryParse(id);
            if (key == null) return null;
            var item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(key);
            if (item == null || item == net.minecraft.world.item.Items.AIR) return null;
            return MeepediaScreen.forItem(parent, item, section);
        });
    }
}
