package autodrain;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

public class ConfigScreen extends Screen {
    private static final String[] TABS = {"Genel", "Hedef", "Yerleştirme", "Profiller"};

    private final Screen parent;
    private final List<String> help = new ArrayList<>(); // her satirin aciklamasi
    private int tab;
    private int confirmSlot; // uzerine yazma onayi bekleyen profil
    private String status = "";

    public ConfigScreen(Screen parent) {
        super(Text.literal("AutoDrain Ayarları"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = AutoDrain.config;
        help.clear();

        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            ButtonWidget button = ButtonWidget.builder(Text.literal(TABS[i]), b -> {
                tab = index;
                confirmSlot = 0;
                status = "";
                clearAndInit();
            }).dimensions(width / 2 - 155 + i * 78, 24, 76, 20).build();
            button.active = i != tab;
            addDrawableChild(button);
        }

        if (tab == 0) {
            toggle("Mod", () -> c.enabled, v -> c.enabled = v,
                    "Her şeyi açar/kapatır. Oyunda R tuşu.");
            toggle("Yemek yerken dur", () -> c.pauseWhileUsing, v -> c.pauseWhileUsing = v,
                    "Elma, iksir, kalkan kullanırken slot değiştirmez.");
            toggle("Sadece silah tutarken", () -> c.weaponOnly, v -> c.weaponOnly = v,
                    "Kılıç, balta, gürz veya ağ tutarken çalışır.");
            toggle("Eski slota dön", () -> c.switchBack, v -> c.switchBack = v,
                    "Ağı koyunca önceki eşyana geri döner.");
            toggle("Bildirim", () -> c.notify, v -> c.notify = v,
                    "Su kapatılınca ekranda yazı gösterir.");
            toggle("Kendi suyumu yok say", () -> c.ignoreOwnWater, v -> c.ignoreOwnWater = v,
                    "Kovayla koyduğun suyu kapatmaz.");
        } else if (tab == 1) {
            toggle("Rakip şartı", () -> c.needPlayer, v -> c.needPlayer = v,
                    "Sadece suyun yanında bir oyuncu varsa kapatır.");
            slider("Rakip mesafesi", 1, 6, 0.5, c.playerDistance, v -> c.playerDistance = v,
                    v -> String.format("%.1f blok", v), "Oyuncu suya en fazla bu kadar uzak olabilir.");
            toggle("Sadece kendi ağlarım", () -> c.ownWebsOnly, v -> c.ownWebsOnly = v,
                    "Sadece senin koyduğun ağın yanındaki suyu kapatır.");
            toggle("Sadece ağı bozacak su", () -> c.onlyThreat, v -> c.onlyThreat = v,
                    "Su akıp ağı yok edecekse kapatır, yoksa dokunmaz.");
            slider("Ağa mesafe", 1, 5, 0.5, c.webDistance, v -> c.webDistance = v,
                    v -> String.format("%.1f blok", v), "Üstteki KAPALIYKEN kullanılır.");
            toggle("Eski suyu da kapat", () -> c.coverOld, v -> c.coverOld = v,
                    "Mod kapalıyken veya sen gelmeden konan su da dahil.");
        } else if (tab == 2) {
            slider("Menzil", 1, 4.5, 0.1, c.range, v -> c.range = v,
                    v -> String.format("%.1f blok", v), "Senden en fazla bu kadar uzağa ağ koyar.");
            slider("Tepki gecikmesi", 0, 20, 1, c.delayTicks, v -> c.delayTicks = (int) v,
                    v -> (int) v * 50 + " ms", "Su konduktan sonra beklenen süre. 0 = anında.");
            slider("Ağlar arası bekleme", 1, 20, 1, c.cooldownTicks, v -> c.cooldownTicks = (int) v,
                    v -> (int) v * 50 + " ms", "Art arda ağ harcamayı yavaşlatır.");
            slider("Görüş açısı", 10, 180, 5, c.viewAngle, v -> c.viewAngle = (int) v,
                    v -> v >= 180 ? "her yön" : (int) v + "°", "Nişangahına bu kadar yakın yerlere koyar.");
            toggle("Görünmeyene koyma", () -> c.lineOfSight, v -> c.lineOfSight = v,
                    "Duvar arkasına ve görmediğin yüze koymaz.");
        } else {
            preset("Güvenli", Config.safe(), "Yavaş, dar açı, sadece silah tutarken.");
            preset("Dengeli", Config.balanced(), "Varsayılan ayarlar.");
            preset("Serbest", Config.free(), "Anında, her yöne, her ağ için.");
            for (int slot = 1; slot <= 3; slot++) {
                slotRow(slot, 129 + (slot - 1) * 27);
            }
        }

        addDrawableChild(ButtonWidget.builder(Text.literal("Varsayılana dön"), b -> {
            AutoDrain.config = new Config();
            clearAndInit();
        }).dimensions(width / 2 - 154, 216, 150, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Bitti"), b -> close())
                .dimensions(width / 2 + 4, 216, 150, 20).build());
    }

    private void preset(String name, Config values, String text) {
        addDrawableChild(ButtonWidget.builder(Text.literal(name + " ayarı yükle"),
                b -> apply(values, name + " yüklendi"))
                .dimensions(width / 2 - 100, rowY(), 200, 20).build());
        help.add(text);
    }

    private void slotRow(int slot, int y) {
        boolean full = Config.hasSlot(slot);
        ButtonWidget load = ButtonWidget.builder(
                Text.literal("Profil " + slot + (full ? " yükle" : " (boş)")), b -> {
                    Config saved = Config.loadSlot(slot);
                    if (saved != null) apply(saved, "Profil " + slot + " yüklendi");
                }).dimensions(width / 2 - 154, y, 150, 20).build();
        load.active = full;
        addDrawableChild(load);

        String label = !full ? "Buraya kaydet" : confirmSlot == slot ? "Emin misin? Tekrar bas" : "Üzerine yaz";
        addDrawableChild(ButtonWidget.builder(Text.literal(label), b -> {
            if (full && confirmSlot != slot) {
                confirmSlot = slot;
            } else {
                confirmSlot = 0;
                status = AutoDrain.config.saveSlot(slot) ? "Profil " + slot + " kaydedildi" : "Kaydedilemedi";
            }
            clearAndInit();
        }).dimensions(width / 2 + 4, y, 150, 20).build());
    }

    // Ayarlarin kopyasini gecerli yap; modun acik/kapali durumu degismez
    private void apply(Config values, String message) {
        values.enabled = AutoDrain.config.enabled;
        AutoDrain.config = values;
        AutoDrain.config.save();
        confirmSlot = 0;
        status = message;
        clearAndInit();
    }

    private int rowY() {
        return 48 + help.size() * 27;
    }

    private void toggle(String name, BooleanSupplier get, Consumer<Boolean> set, String text) {
        addDrawableChild(ButtonWidget.builder(label(name, get.getAsBoolean()), b -> {
            set.accept(!get.getAsBoolean());
            b.setMessage(label(name, get.getAsBoolean()));
        }).dimensions(width / 2 - 100, rowY(), 200, 20).build());
        help.add(text);
    }

    private static Text label(String name, boolean on) {
        return Text.literal(name + ": " + (on ? "AÇIK" : "KAPALI"));
    }

    private void slider(String name, double min, double max, double step, double current,
                        DoubleConsumer set, DoubleFunction<String> format, String text) {
        double start = Math.max(0, Math.min(1, (current - min) / (max - min)));
        addDrawableChild(new SliderWidget(width / 2 - 100, rowY(), 200, 20,
                Text.literal(name + ": " + format.apply(current)), start) {
            private double real() {
                return Math.round((min + value * (max - min)) / step) * step;
            }

            @Override
            protected void updateMessage() {
                setMessage(Text.literal(name + ": " + format.apply(real())));
            }

            @Override
            protected void applyValue() {
                set.accept(real());
            }
        });
        help.add(text);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 10, 0xFFFFFFFF);
        if (tab == 3) {
            context.drawCenteredTextWithShadow(textRenderer, Text.literal(status),
                    width / 2, 206, 0xFF55FF55);
        }
        for (int i = 0; i < help.size(); i++) {
            context.drawCenteredTextWithShadow(textRenderer, Text.literal(help.get(i)),
                    width / 2, 69 + i * 27, 0xFFAAAAAA);
        }
    }

    @Override
    public void close() {
        AutoDrain.config.save();
        client.setScreen(parent);
    }
}
