package autodrain;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.tooltip.Tooltip;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

public class ConfigScreen extends Screen {
    private static final String[] TABS = {"Genel", "Hedef", "Koyma", "Görüş", "Liste", "Profil"};

    private static final int PANEL = 0xD0101418, CARD = 0x30FFFFFF, ACCENT = 0xFF3DDC84;
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFFB0B8C0;

    private record Row(String name, String text, int y) {}

    private final Screen parent;
    private final List<Row> rows = new ArrayList<>();
    private int tab, confirmSlot, left, panelWidth, step, buttonsY;
    private String status = "";
    private int page;

    public ConfigScreen(Screen parent) {
        super(Text.literal("AutoDrain Ayarları"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = AutoDrain.config;
        rows.clear();
        panelWidth = Math.min(460, width - 8);
        // Ekran yüksekse satırlar arası açılır
        step = Math.max(28, Math.min(38, (height - 72) / 6));
        buttonsY = Math.max(216, 44 + 6 * step);
        left = (width - panelWidth) / 2;

        int tabWidth = (panelWidth - 8) / TABS.length;
        for (int i = 0; i < TABS.length; i++) {
            int index = i;
            ButtonWidget button = ButtonWidget.builder(Text.literal(TABS[i]), b -> {
                tab = index;
                confirmSlot = 0;
                status = "";
                clearAndInit();
            }).dimensions(left + 4 + i * tabWidth, 20, tabWidth - 2, 18).build();
            button.active = i != tab;
            addDrawableChild(button);
        }

        switch (tab) {
            case 0 -> {
                toggle("Mod", "R tuşuyla da açılır", () -> c.enabled, v -> c.enabled = v);
                toggle("Yemek yerken dur", "Elma, iksir, kalkan bölünmez", () -> c.pauseWhileUsing, v -> c.pauseWhileUsing = v);
                toggle("Sadece silah tutarken", "Kılıç, balta, gürz, ağ", () -> c.weaponOnly, v -> c.weaponOnly = v);
                toggle("Eski slota dön", "Ağdan sonra eşyana döner", () -> c.switchBack, v -> c.switchBack = v);
                toggle("Bildirim", "Su kapanınca yazı gösterir", () -> c.notify, v -> c.notify = v);
                toggle("Kendi suyumu yok say", "Senin kovana dokunmaz", () -> c.ignoreOwnWater, v -> c.ignoreOwnWater = v);
            }
            case 1 -> {
                toggle("Rakip şartı", "Yakında rakip yoksa koymaz", () -> c.needPlayer, v -> c.needPlayer = v);
                slider("Rakip mesafesi", "Rakip en fazla bu kadar uzakta", 1, 6, 0.5, c.playerDistance,
                        v -> c.playerDistance = v, v -> String.format("%.1f blok", v));
                toggle("Sadece kendi ağlarım", "Başkasının ağını korumaz", () -> c.ownWebsOnly, v -> c.ownWebsOnly = v);
                toggle("Sadece ağı bozacak su", "Ağa akmayacak suya dokunmaz", () -> c.onlyThreat, v -> c.onlyThreat = v);
                slider("Ağa mesafe", "Üstteki kapalıyken geçerli", 1, 5, 0.5, c.webDistance,
                        v -> c.webDistance = v, v -> String.format("%.1f blok", v));
                toggle("Eski suyu da kapat", "Önceden konan sular dahil", () -> c.coverOld, v -> c.coverOld = v);
            }
            case 2 -> {
                slider("Menzil", "En uzak koyma mesafesi", 1, 4.5, 0.1, c.range,
                        v -> c.range = v, v -> String.format("%.1f blok", v));
                slider("Tepki gecikmesi", "İlk ağdan önce bekleme", 0, 20, 1, c.delayTicks,
                        v -> c.delayTicks = (int) v, v -> (int) v * 50 + " ms");
                slider("Ağlar arası bekleme", "Sonraki ağdan önce bekleme", 1, 20, 1, c.cooldownTicks,
                        v -> c.cooldownTicks = (int) v, v -> (int) v * 50 + " ms");
                toggle("Görünmeyene koyma", "Duvar arkasına koymaz", () -> c.lineOfSight, v -> c.lineOfSight = v);
            }
            case 3 -> initView(c);
            case 4 -> initList(c);
            default -> {
                preset("Güvenli", "Yavaş, dar açı, silahla", Config.safe());
                preset("Dengeli", "Varsayılan ayarlar", Config.balanced());
                preset("Serbest", "Anında, her yöne, her ağ", Config.free());
                for (int slot = 1; slot <= 3; slot++) slotRow(slot, 46 + 3 * step + (slot - 1) * 26);
            }
        }

        addDrawableChild(ButtonWidget.builder(Text.literal("Varsayılana dön"), b -> apply(new Config(), "Sıfırlandı"))
                .dimensions(width / 2 - 154, buttonsY, 150, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Kaydet ve çık"), b -> close())
                .dimensions(width / 2 + 4, buttonsY, 150, 20).build());
    }

    // ---- Liste sekmesi ----
    private void initList(Config c) {
        addDrawableChild(ButtonWidget.builder(listLabel(c.listMode), b -> {
            c.listMode = Config.ListMode.values()[(c.listMode.ordinal() + 1) % 3];
            b.setMessage(listLabel(c.listMode));
        }).dimensions(left + 8, 44, panelWidth - 16, 20).build());

        TextFieldWidget field = new TextFieldWidget(textRenderer, left + 9, 69, panelWidth - 80, 18,
                Text.literal("Oyuncu adı"));
        field.setMaxLength(16);
        field.setPlaceholder(Text.literal("Oyuncu adı yaz"));
        addDrawableChild(field);
        addDrawableChild(ButtonWidget.builder(Text.literal("Ekle"), b -> {
            c.addPlayer(field.getText().trim());
            clearAndInit();
        }).dimensions(left + panelWidth - 64, 68, 56, 20).build());

        int pages = Math.max(1, (c.players.size() + 4) / 5);
        page = Math.min(page, pages - 1);
        for (int i = page * 5; i < Math.min(c.players.size(), page * 5 + 5); i++) {
            String name = c.players.get(i);
            int y = 92 + (i % 5) * 20;
            addDrawableChild(ButtonWidget.builder(Text.literal(name + "  ✕ sil"), b -> {
                c.removePlayer(name);
                clearAndInit();
            }).dimensions(left + 8, y, panelWidth - 16, 18).build());
        }
        if (pages > 1) {
            addDrawableChild(ButtonWidget.builder(Text.literal("Sayfa " + (page + 1) + "/" + pages + " ▶"), b -> {
                page = (page + 1) % pages;
                clearAndInit();
            }).dimensions(width / 2 - 50, 194, 100, 18).build());
        }
    }

    private static Text listLabel(Config.ListMode mode) {
        return Text.literal(switch (mode) {
            case KAPALI -> "Liste: KAPALI";
            case BEYAZ -> "Beyaz liste: bunların suyuna dokunma";
            case KARA -> "Kara liste: sadece bunların suyunu kapat";
        });
    }

    // ---- Görüş sekmesi ----
    private void initView(Config c) {
        addDrawableChild(makeSlider(left + 8, 42, panelWidth - 16, 10, 180, 5, c.viewAngle,
                v -> c.viewAngle = (int) v, v -> "Görüş açısı: " + angleName((int) v)));
        String[] names = {"Dar 30°", "Orta 60°", "Geniş 90°", "Her yön"};
        int[] angles = {30, 60, 90, 180};
        int w = (panelWidth - 16) / 4;
        for (int i = 0; i < 4; i++) {
            int angle = angles[i];
            addDrawableChild(ButtonWidget.builder(Text.literal(names[i]), b -> {
                c.viewAngle = angle;
                clearAndInit();
            }).dimensions(left + 8 + i * w, 64, w - 2, 18).build());
        }
    }

    private static String angleName(int angle) {
        return angle >= 180 ? "her yön" : "±" + angle + "°";
    }

    // Solda oyun ekranın (yeşil = ağ koyabileceği alan), sağda kuşbakışı koni
    private void drawView(DrawContext context) {
        int angle = AutoDrain.config.viewAngle;
        int boxH = 90, boxW = 160;
        int x = left + 12, y = 96;
        double half = Math.tan(Math.toRadians(client.options.getFov().getValue()) / 2);
        double limit = angle >= 90 ? Double.MAX_VALUE : Math.tan(Math.toRadians(angle));

        context.fill(x - 1, y - 1, x + boxW + 1, y + boxH + 1, WHITE);
        context.fill(x, y, x + boxW, y + boxH, 0xFF30363D);
        int covered = 0;
        for (int row = 0; row < boxH; row++) {
            double dy = (row + 0.5 - boxH / 2.0) / (boxH / 2.0) * half;
            if (Math.abs(dy) > limit) continue;
            double dx = angle >= 90 ? 1e9 : Math.sqrt(limit * limit - dy * dy);
            int reach = (int) Math.min(boxW / 2.0, dx / half * (boxH / 2.0));
            context.fill(x + boxW / 2 - reach, y + row, x + boxW / 2 + reach, y + row + 1, 0x903DDC84);
            covered += reach * 2;
        }
        context.fill(x + boxW / 2 - 4, y + boxH / 2, x + boxW / 2 + 5, y + boxH / 2 + 1, WHITE);
        context.fill(x + boxW / 2, y + boxH / 2 - 4, x + boxW / 2 + 1, y + boxH / 2 + 5, WHITE);

        int cx = left + panelWidth - 60, cy = y + 45, r = 42;
        for (int px = -r; px < r; px += 2) {
            for (int py = -r; py < r; py += 2) {
                if (px * px + py * py > r * r) continue;
                double off = Math.toDegrees(Math.abs(Math.atan2(px + 1, -(py + 1)))); // 0 = ileri
                context.fill(cx + px, cy + py, cx + px + 2, cy + py + 2, off <= angle ? ACCENT : 0xFF30363D);
            }
        }
        context.fill(cx - 2, cy - 2, cx + 2, cy + 2, WHITE); // sen

        int percent = Math.round(covered * 100f / (boxW * boxH));
        context.drawCenteredTextWithShadow(textRenderer, "Ekranının %" + percent + " kadarı",
                x + boxW / 2, 190, WHITE);
        context.drawCenteredTextWithShadow(textRenderer, "Kuşbakışı: " + Math.min(360, angle * 2) + "°",
                cx, 190, WHITE);
        context.drawCenteredTextWithShadow(textRenderer, "Yeşil alanın dışındaki yere ağ koyulmaz",
                width / 2, 203, GRAY);
    }

    // ---- Satırlar ----
    private int nextRow(String name, String text) {
        int y = 42 + rows.size() * step;
        rows.add(new Row(name, text, y));
        return y;
    }

    private void toggle(String name, String text, BooleanSupplier get, Consumer<Boolean> set) {
        int y = nextRow(name, text);
        addDrawableChild(ButtonWidget.builder(onOff(get.getAsBoolean()), b -> {
            set.accept(!get.getAsBoolean());
            b.setMessage(onOff(get.getAsBoolean()));
        }).tooltip(Tooltip.of(Text.literal(text))).dimensions(left + panelWidth - 104, y + (step - 22) / 2, 96, 20).build());
    }

    private static Text onOff(boolean on) {
        return Text.literal(on ? "● AÇIK" : "○ KAPALI").formatted(on ? Formatting.GREEN : Formatting.RED);
    }

    private void slider(String name, String text, double min, double max, double step, double current,
                        DoubleConsumer set, DoubleFunction<String> format) {
        int y = nextRow(name, text);
        SliderWidget widget = makeSlider(left + panelWidth - 104, y + (this.step - 22) / 2, 96, min, max, step, current, set, format);
        widget.setTooltip(Tooltip.of(Text.literal(text)));
        addDrawableChild(widget);
    }

    private SliderWidget makeSlider(int x, int y, int w, double min, double max, double step, double current,
                                    DoubleConsumer set, DoubleFunction<String> format) {
        double start = Math.max(0, Math.min(1, (current - min) / (max - min)));
        return new SliderWidget(x, y, w, 20, Text.literal(format.apply(current)), start) {
            private double real() {
                return Math.round((min + value * (max - min)) / step) * step;
            }

            @Override
            protected void updateMessage() {
                setMessage(Text.literal(format.apply(real())));
            }

            @Override
            protected void applyValue() {
                set.accept(real());
            }
        };
    }

    // ---- Profiller ----
    private void preset(String name, String text, Config values) {
        int y = nextRow(name, text);
        addDrawableChild(ButtonWidget.builder(Text.literal("Yükle"), b -> apply(values, name + " yüklendi"))
                .dimensions(left + panelWidth - 104, y + (step - 22) / 2, 96, 20).build());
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

    private void apply(Config values, String message) {
        values.enabled = AutoDrain.config.enabled; // modun açık/kapalı durumu değişmez
        values.listMode = AutoDrain.config.listMode; // oyuncu listen de korunur
        values.players = AutoDrain.config.players;
        AutoDrain.config = values;
        AutoDrain.config.save();
        confirmSlot = 0;
        status = message;
        clearAndInit();
    }

    // ---- Çizim ----
    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        // Panel ve kartlar düğmelerden önce çizilir
        context.fill(left, 2, left + panelWidth, buttonsY + 23, PANEL);
        context.fill(left, 2, left + panelWidth, 4, ACCENT);
        for (Row row : rows) {
            context.fill(left + 4, row.y(), left + panelWidth - 4, row.y() + step - 2, CARD);
            context.fill(left + 4, row.y(), left + 6, row.y() + step - 2, ACCENT);
        }

        super.render(context, mouseX, mouseY, delta);

        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 8, WHITE);
        int room = panelWidth - 122;
        for (Row row : rows) {
            context.drawTextWithShadow(textRenderer, row.name(), left + 12, row.y() + (step - 22) / 2 + 1, WHITE);
            context.drawTextWithShadow(textRenderer, textRenderer.trimToWidth(row.text(), room),
                    left + 12, row.y() + (step - 22) / 2 + 12 + (step - 28) / 3, GRAY);
        }
        if (tab == 3) drawView(context);
        if (tab == 5) context.drawCenteredTextWithShadow(textRenderer, status, width / 2, 206, ACCENT);
    }

    @Override
    public void close() {
        AutoDrain.config.save();
        client.setScreen(parent);
    }
}