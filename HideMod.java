package pl.hidemod;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mod tylko po stronie klienta.
 *
 * H - po wcisnieciu ukrywa WSZYSTKICH graczy (modele, nametagi i hitboxy), z wyjatkiem tych z listy.
 *     Wcisniecie jeszcze raz pokazuje wszystkich.
 * J - najedz celownikiem na gracza/NPC i wcisnij: trafia na liste wyjatkow (zawsze widoczny).
 *     Wcisniecie jeszcze raz na nim usuwa go z listy. Oznaczaj PRZED wcisnieciem H
 *     (ukrytych graczy nie da sie wycelowac).
 * K - czysci cala liste wyjatkow.
 *
 * Lista zapisuje sie w config/hidemod-widoczni.txt (jeden nick na linie).
 *
 * Tryb normalny: gracze sa tylko nie rysowani i nietrafialni (wylaczenie dziala od razu).
 * Tryb awaryjny: wlacza sie sam, gdy "haki" w renderowaniu gry nie dzialaja - wtedy gracze
 * sa usuwani ze swiata (znikaja, ale po wylaczeniu wracaja dopiero, gdy znow wejda w zasieg).
 */
public class HideMod implements ClientModInitializer {

    private static final Logger LOGGER = LoggerFactory.getLogger("HideMod");

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("hidemod", "main"));

    // Nicki, ktorych NIE ukrywamy
    private static final Set<String> visibleNames = ConcurrentHashMap.newKeySet();
    private static volatile boolean hidden = false;

    /** Ustawiane przez mixin renderowania, gdy ten naprawde dziala. */
    public static volatile boolean renderMixinActive = false;
    private boolean mixinLogged = false;

    private KeyMapping toggleKey;
    private KeyMapping markKey;
    private KeyMapping clearKey;
    private Path listFile;

    @Override
    public void onInitializeClient() {
        listFile = FabricLoader.getInstance().getConfigDir().resolve("hidemod-widoczni.txt");
        loadList();

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.hidemod.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY));
        markKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.hidemod.mark", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));
        clearKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.hidemod.clear", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_K, CATEGORY));

        ClientTickEvents.START_CLIENT_TICK.register(this::onTick);
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);

        LOGGER.info("[HideMod] zaladowany");
    }

    private void onTick(Minecraft client) {
        if (renderMixinActive && !mixinLogged) {
            mixinLogged = true;
            LOGGER.info("[HideMod] mixin renderowania dziala (tryb normalny)");
        }

        while (toggleKey.consumeClick()) {
            hidden = !hidden;
            if (hidden) {
                say(client, "Gracze: UKRYCI (" + summary(client) + ", "
                        + (renderMixinActive ? "tryb normalny" : "tryb awaryjny") + ")");
            } else {
                say(client, "Gracze: WIDOCZNI");
            }
        }

        while (markKey.consumeClick()) {
            Entity target = client.crosshairPickEntity;
            if (target instanceof AbstractClientPlayer && target != client.player) {
                String name = target.getScoreboardName();
                if (visibleNames.add(name)) {
                    say(client, "Zawsze widoczny: " + name);
                } else {
                    visibleNames.remove(name);
                    say(client, "Usunieto z listy widocznych: " + name);
                }
                saveList();
            } else {
                say(client, "Najedz celownikiem na gracza/NPC i wcisnij ponownie");
            }
        }

        while (clearKey.consumeClick()) {
            visibleNames.clear();
            saveList();
            say(client, "Wyczyszczono liste widocznych");
        }

        // Tryb awaryjny: jesli mixin renderowania nie dziala, usuwamy graczy ze swiata
        if (hidden && !renderMixinActive && client.level != null && client.player != null) {
            for (AbstractClientPlayer p : new ArrayList<>(client.level.players())) {
                if (p != client.player && !isException(p)) {
                    client.level.removeEntity(p.getId(), Entity.RemovalReason.DISCARDED);
                }
            }
        }
    }

    /** "ukrywam X z Y": ilu z widocznych dookola "graczy" zniknie (reszta jest na liscie wyjatkow). */
    private static String summary(Minecraft client) {
        if (client.level == null) return "brak swiata";
        int total = 0;
        int hide = 0;
        for (AbstractClientPlayer p : client.level.players()) {
            if (p == client.player) continue;
            total++;
            if (!isException(p)) hide++;
        }
        return "ukrywam " + hide + " z " + total;
    }

    private static void say(Minecraft client, String text) {
        if (client.player != null) {
            client.player.displayClientMessage(Component.literal(text), true);
        }
    }

    /** Wywolywane z mixinow: czy ten byt ma byc teraz niewidoczny i nietrafialny? */
    public static boolean shouldHide(Entity entity) {
        if (!hidden) return false;
        if (!(entity instanceof AbstractClientPlayer)) return false;
        if (entity == Minecraft.getInstance().player) return false;
        return !isException(entity);
    }

    private static boolean isException(Entity entity) {
        String name = entity.getScoreboardName();
        return name != null && visibleNames.contains(name);
    }

    private void loadList() {
        try {
            if (Files.exists(listFile)) {
                for (String line : Files.readAllLines(listFile)) {
                    String name = line.trim();
                    if (!name.isEmpty()) visibleNames.add(name);
                }
            }
        } catch (IOException ignored) {
            // brak pliku / blad odczytu - zaczynamy z pusta lista
        }
    }

    private void saveList() {
        try {
            List<String> lines = new ArrayList<>(visibleNames);
            Files.write(listFile, lines);
        } catch (IOException ignored) {
            // nie udalo sie zapisac - lista dziala do konca sesji
        }
    }
}
