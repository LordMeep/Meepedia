package de.lordmeep.meepedia;

import com.mojang.blaze3d.platform.InputConstants;

import de.lordmeep.meep.MeepOS;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;

/** Meepedia: das Minecraft-Wiki im Spiel. Baut auf MeepOS auf. */
public class Meepedia implements ClientModInitializer {

    public static final String ID = "meepedia";
    private static KeyMapping OPEN_KEY;

    public static KeyMapping openKey() {
        return OPEN_KEY;
    }

    @Override
    public void onInitializeClient() {
        // M: Meepedia öffnen (später: Seite zu dem, was man anschaut). Steht bei den MeepOS-Tasten.
        OPEN_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.meepedia.open", InputConstants.Type.KEYBOARD,
                InputConstants.KEY_M, MeepOS.MEEP_CATEGORY));
        // M/R/U in Inventaren und die Itemliste rechts daneben
        de.lordmeep.meepedia.inv.InventoryHooks.register();
        // Datenverzeichnis im Hintergrund bauen, sobald das Spiel läuft (≈ 1–2 s, blockiert nichts)
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STARTED.register(mc ->
                de.lordmeep.meepedia.data.MeepediaIndex.load().thenAccept(idx -> {
                    if (idx == null) return;
                    System.out.println("[Meepedia] Data ready: " + idx.summary());
                    idx.problems.stream().limit(20).forEach(p -> System.out.println("[Meepedia]   " + p));
                }));
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (OPEN_KEY.consumeClick()) {
                if (mc.gui.screen() != null) continue;
                // Block im Fadenkreuz → direkt seine Seite
                net.minecraft.world.item.Item target = null;
                if (mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                        && mc.level != null) {
                    target = mc.level.getBlockState(bh.getBlockPos()).getBlock().asItem();
                    if (target == net.minecraft.world.item.Items.AIR) target = null;
                }
                mc.gui.setScreen(target != null ? MeepediaScreen.forItem(null, target) : new MeepediaScreen(null));
            }
        });
    }
}
