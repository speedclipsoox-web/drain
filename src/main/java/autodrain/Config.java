package autodrain;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class Config {
    // Oyuncu listesi
    public enum ListMode { KAPALI, BEYAZ, KARA }
    public ListMode listMode = ListMode.KAPALI;
    public java.util.List<String> players = new java.util.ArrayList<>();

    public boolean isListed(String name) {
        return players.stream().anyMatch(name::equalsIgnoreCase);
    }

    public void addPlayer(String name) {
        if (!name.isEmpty() && !isListed(name)) players.add(name);
    }

    public void removePlayer(String name) {
        players.removeIf(name::equalsIgnoreCase);
    }

    // Genel
    public boolean enabled = true;
    public boolean pauseWhileUsing = true;
    public boolean weaponOnly = false;
    public boolean switchBack = true;
    public boolean notify = true;
    // Hedef
    public boolean needPlayer = true;
    public double playerDistance = 3.0;
    public boolean ownWebsOnly = true;
    public boolean onlyThreat = true;    // sadece agi bozacak su
    public double webDistance = 2.0;
    public boolean ignoreOwnWater = true;
    public boolean coverOld = false;     // once konulmus sular da hedef
    // Yerlestirme
    public double range = 4.5;
    public int delayTicks = 2;
    public int cooldownTicks = 4;
    public int viewAngle = 70;
    public boolean lineOfSight = true;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("autodrain.json");
    }

    // ---- Hazir ayarlar ----
    public static Config safe() {
        Config c = new Config();
        c.weaponOnly = true;
        c.delayTicks = 5;
        c.cooldownTicks = 8;
        c.viewAngle = 45;
        c.range = 4.0;
        return c;
    }

    public static Config balanced() {
        return new Config();
    }

    public static Config free() {
        Config c = new Config();
        c.ownWebsOnly = false;
        c.playerDistance = 5.0;
        c.delayTicks = 0;
        c.cooldownTicks = 1;
        c.viewAngle = 180;
        c.lineOfSight = false;
        return c;
    }

    // ---- Kayitli profiller (config/autodrain-profil1.json ...) ----
    private static Path slotPath(int slot) {
        return FabricLoader.getInstance().getConfigDir().resolve("autodrain-profil" + slot + ".json");
    }

    public static boolean hasSlot(int slot) {
        return Files.exists(slotPath(slot));
    }

    public boolean saveSlot(int slot) {
        try {
            Files.writeString(slotPath(slot), GSON.toJson(this));
            return true;
        } catch (IOException e) {
            System.err.println("[AutoDrain] profil kaydedilemedi: " + e.getMessage());
            return false;
        }
    }

    public static Config loadSlot(int slot) {
        try {
            return GSON.fromJson(Files.readString(slotPath(slot)), Config.class);
        } catch (IOException | RuntimeException e) {
            System.err.println("[AutoDrain] profil okunamadi: " + e.getMessage());
            return null;
        }
    }

    public static Config load() {
        try {
            if (Files.exists(path())) {
                Config c = GSON.fromJson(Files.readString(path()), Config.class);
                if (c != null) return c;
            }
        } catch (IOException | RuntimeException e) {
            System.err.println("[AutoDrain] ayar okunamadi: " + e.getMessage());
            return new Config();
        }
        Config c = new Config();
        c.save();
        return c;
    }

    public void save() {
        try {
            Files.writeString(path(), GSON.toJson(this));
        } catch (IOException e) {
            System.err.println("[AutoDrain] ayar kaydedilemedi: " + e.getMessage());
        }
    }
}
