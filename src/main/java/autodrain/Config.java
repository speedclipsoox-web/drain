package autodrain;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class Config {
    public boolean enabled = true;
    public double range = 4.5;            // en fazla mesafe (blok)
    public int delayTicks = 2;            // su gorulunce bekleme (20 tick = 1 sn)
    public int cooldownTicks = 4;         // iki orumcek agi arasi bekleme
    public boolean lineOfSight = true;   // sadece gorunen yuze koy
    public int viewAngle = 60;           // bakis yonunden en fazla aci, 180 = her yon
    public boolean switchBack = true;     // eski slota don
    public boolean onlyNearCobweb = true; // sadece orumcek agi yanindaki su
    public boolean onlyNearPlayer = true; // sadece baska oyuncu yanindaki su
    public double playerDistance = 3.0;   // "yaninda" mesafesi
    public boolean ignoreOwnWater = true; // kendi koydugun suyu kapatma

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static Path path() {
        return FabricLoader.getInstance().getConfigDir().resolve("autodrain.json");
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
