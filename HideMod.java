package pl.hidemod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;

/**
 * Mod tylko po stronie klienta.
 * Po wcisnieciu klawisza (domyslnie H) wszyscy INNI gracze znikaja z Twojego swiata:
 * nie widac ich modeli ani nametagow i nie maja hitboxow (mozna bic i celowac "przez nich").
 * Moby i reszta bytow zostaja nietkniete. Serwer o niczym nie wie.
 */
public class HideMod implements ClientModInitializer {

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("hidemod", "main"));

    private KeyMapping toggleKey;
    private boolean hidden = false;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.hidemod.toggle",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_H,      // domyslny klawisz - zmienisz w Opcje > Sterowanie
                CATEGORY
        ));

        // Dwa razy w tickniecie (przed i po), zeby gracze, ktorzy wlasnie sie pojawili,
        // jak najkrocej byli widoczni.
        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft client) {
        while (toggleKey.consumeClick()) {
            hidden = !hidden;
            if (client.player != null) {
                client.player.displayClientMessage(
                        Component.literal(hidden ? "Gracze: UKRYCI" : "Gracze: WIDOCZNI (wroca, gdy znow wejda w Twoj zasieg)"),
                        true
                );
            }
        }

        if (!hidden || client.level == null || client.player == null) return;

        // Kopia listy, bo usuwamy elementy w trakcie przegladania
        for (AbstractClientPlayer p : new ArrayList<>(client.level.players())) {
            if (p != client.player) {
                client.level.removeEntity(p.getId(), Entity.RemovalReason.DISCARDED);
            }
        }
    }
}
