package autodrain;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;

public class ConfigScreen extends Screen {
    private final Screen parent;
    private int count;

    public ConfigScreen(Screen parent) {
        super(Text.literal("AutoDrain Ayarlari"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        Config c = AutoDrain.config;
        count = 0;
        toggle("Mod", () -> c.enabled, v -> c.enabled = v);
        toggle("Eski slota don", () -> c.switchBack, v -> c.switchBack = v);
        toggle("Sadece ag yaninda", () -> c.onlyNearCobweb, v -> c.onlyNearCobweb = v);
        toggle("Sadece oyuncu yaninda", () -> c.onlyNearPlayer, v -> c.onlyNearPlayer = v);
        toggle("Sadece gorunen yuz", () -> c.lineOfSight, v -> c.lineOfSight = v);
        toggle("Kendi suyumu yok say", () -> c.ignoreOwnWater, v -> c.ignoreOwnWater = v);
        slider("Gorus acisi", 10, 180, 5, c.viewAngle, v -> c.viewAngle = (int) v,
                v -> v >= 180 ? "her yon" : (int) v + " derece");
        slider("Menzil", 1, 4.5, 0.1, c.range, v -> c.range = v, v -> String.format("%.1f blok", v));
        slider("Gecikme", 0, 40, 1, c.delayTicks, v -> c.delayTicks = (int) v, v -> (int) v + " tick");
        slider("Bekleme", 0, 40, 1, c.cooldownTicks, v -> c.cooldownTicks = (int) v, v -> (int) v + " tick");
        slider("Oyuncu mesafesi", 1, 6, 0.5, c.playerDistance, v -> c.playerDistance = v,
                v -> String.format("%.1f blok", v));

        preset("Guvenli ayar", true, 60, 4, width / 2 - 155);
        preset("Serbest ayar", false, 180, 2, width / 2 + 5);
        addDrawableChild(ButtonWidget.builder(Text.literal("Bitti"), b -> close())
                .dimensions(width / 2 - 75, 206, 150, 20).build());
    }

    private void preset(String name, boolean sight, int angle, int delay, int x) {
        addDrawableChild(ButtonWidget.builder(Text.literal(name), b -> {
            AutoDrain.config.lineOfSight = sight;
            AutoDrain.config.viewAngle = angle;
            AutoDrain.config.delayTicks = delay;
            clearAndInit();
        }).dimensions(x, 182, 150, 20).build());
    }

    private int nextX() { return width / 2 - 155 + (count % 2) * 160; }

    private int nextY() { return 32 + (count++ / 2) * 24; }

    private void toggle(String name, BooleanSupplier get, Consumer<Boolean> set) {
        int x = nextX(), y = nextY();
        addDrawableChild(ButtonWidget.builder(label(name, get.getAsBoolean()), b -> {
            set.accept(!get.getAsBoolean());
            b.setMessage(label(name, get.getAsBoolean()));
        }).dimensions(x, y, 150, 20).build());
    }

    private static Text label(String name, boolean on) {
        return Text.literal(name + ": " + (on ? "ACIK" : "KAPALI"));
    }

    private void slider(String name, double min, double max, double step, double current,
                        DoubleConsumer set, DoubleFunction<String> format) {
        int x = nextX(), y = nextY();
        double start = Math.max(0, Math.min(1, (current - min) / (max - min)));
        SliderWidget widget = new SliderWidget(x, y, 150, 20,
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
        };
        addDrawableChild(widget);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawCenteredTextWithShadow(textRenderer, title, width / 2, 14, 0xFFFFFFFF);
    }

    @Override
    public void close() {
        AutoDrain.config.save();
        client.setScreen(parent);
    }
}
