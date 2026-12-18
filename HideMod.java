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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Mod tylko po stronie klienta.
 *
 * H - ukryj / pokaz prawdziwych graczy (nie widac ich ani nametagow, nie maja hitboxa).
 * J - najedz celownikiem na NPC i wcisnij: oznaczasz go jako NPC (nigdy nie bedzie ukrywany).
 *     Wcisniecie jeszcze raz na tym samym NPC odznacza go. Lista zapisuje sie w pliku
 *     config/hidemod-npc.txt (jeden nick na linie).
 *
 * Wylaczenie ukrywania dziala natychmiast - gracze caly czas istnieja w swiecie, tylko ich nie rysujemy.
 */
public class HideMod implements ClientModInitializer {

    // Prawdziwy nick w Minecrafcie: 3-16 znakow, litery/cyfry/podkreslnik.
    // Byty o innych "nickach" (spacje, polskie znaki, krotkie/dlugie napisy) traktujemy jak NPC.
    private static final Pattern REAL_NICK = Pattern.compile("^[A-Za-z0-9_]{3,16}$");

    private static final KeyMapping.Category CATEGORY =
            KeyMapping.Category.register(Identifier.fromNamespaceAndPath("hidemod", "main"));

    private static final Set<String> npcNames = ConcurrentHashMap.newKeySet();
    private static volatile boolean hidden = false;

    private KeyMapping toggleKey;
    private KeyMapping markKey;
    private Path npcFile;

    @Override
    public void onInitializeClient() {
        npcFile = FabricLoader.getInstance().getConfigDir().resolve("hidemod-npc.txt");
        loadNpcs();

        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.hidemod.toggle", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_H, CATEGORY));
        markKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.hidemod.mark_npc", InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_J, CATEGORY));

        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
    }

    private void onTick(Minecraft client) {
        while (toggleKey.consumeClick()) {
            hidden = !hidden;
            say(client, hidden ? "Gracze: UKRYCI" : "Gracze: WIDOCZNI");
        }

        while (markKey.consumeClick()) {
            Entity target = client.crosshairPickEntity;
            if (target instanceof AbstractClientPlayer && target != client.player) {
                String name = target.getScoreboardName();
                if (npcNames.add(name)) {
                    say(client, "Oznaczono jako NPC: " + name);
                } else {
                    npcNames.remove(name);
                    say(client, "Odznaczono NPC: " + name);
                }
                saveNpcs();
            } else {
                say(client, "Najedz celownikiem na NPC i wcisnij ponownie");
            }
        }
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
        return isRealPlayer(entity);
    }

    private static boolean isRealPlayer(Entity entity) {
        String name = entity.getScoreboardName();
        if (name == null) return false;
        if (npcNames.contains(name)) return false;               // recznie oznaczony NPC
        if (entity.getUUID().version() == 2) return false;       // NPC-e z Citizens maja UUID v2
        return REAL_NICK.matcher(name).matches();                // nick musi wygladac jak prawdziwy
    }

    private void loadNpcs() {
        try {
            if (Files.exists(npcFile)) {
                for (String line : Files.readAllLines(npcFile)) {
                    String name = line.trim();
                    if (!name.isEmpty()) npcNames.add(name);
                }
            }
        } catch (IOException ignored) {
            // brak pliku / blad odczytu - zaczynamy z pusta lista
        }
    }

    private void saveNpcs() {
        try {
            List<String> lines = new ArrayList<>(npcNames);
            Files.write(npcFile, lines);
        } catch (IOException ignored) {
            // nie udalo sie zapisac - lista dziala do konca sesji
        }
    }
}
