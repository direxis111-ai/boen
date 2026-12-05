package pl.hazardmod;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.List;
import java.util.Locale;

/** Menu pod klawiszem U: nazwa linijki kasy na scoreboardzie, czas, podatek, wyplata... */
public class SettingsScreen extends Screen {
    private final Screen parent;
    private TextFieldWidget label, seconds, tax, minPl, payCmd, ignore, regex;
    private boolean enabled, auto, req, hud, autoDet, autoLearn;
    private boolean showMessages = false;
    private List<Game.Line> lines = List.of();

    public SettingsScreen(Screen parent) {
        super(Text.literal("Hazard - ustawienia"));
        this.parent = parent;
    }

    private static String onOff(String n, boolean b) { return n + ": " + (b ? "\u00a7aTAK" : "\u00a7cNIE"); }

    private ButtonWidget toggle(int x, int y, String name, boolean init, java.util.function.Consumer<Boolean> set) {
        final boolean[] v = {init};
        return addDrawableChild(ButtonWidget.builder(Text.literal(onOff(name, v[0])), b -> {
            v[0] = !v[0]; set.accept(v[0]); b.setMessage(Text.literal(onOff(name, v[0])));
        }).dimensions(x, y, 98, 20).build());
    }

    @Override
    protected void init() {
        Config c = Config.I;
        enabled = c.enabled; auto = c.autoPayout; req = c.requireScoreboard; hud = c.hud;
        autoDet = c.autoDetect; autoLearn = c.autoLearn;
        int x = width / 2 - 205, w = 200, y = 44;
        label = field(x, y, w, c.scoreboardLabel, 40); y += 34;
        seconds = field(x, y, 96, String.valueOf(c.drawSeconds), 6);
        tax = field(x + 104, y, 96, String.valueOf(c.taxPercent), 6); y += 34;
        minPl = field(x, y, 96, String.valueOf(c.minPlayers), 4);
        payCmd = field(x + 104, y, 96, c.payCommand, 60); y += 34;
        ignore = field(x, y, w, c.ignoreWords, 80); y += 34;
        regex = field(x, y, w, c.chatRegex, 400); y += 26;
        toggle(x, y, "Mod", enabled, v -> enabled = v);
        toggle(x + 102, y, "Wyplata", auto, v -> auto = v); y += 22;
        toggle(x, y, "Weryfik.", req, v -> req = v);
        toggle(x + 102, y, "HUD", hud, v -> hud = v); y += 22;
        toggle(x, y, "Auto-linia", autoDet, v -> autoDet = v);
        toggle(x + 102, y, "Auto-/pay", autoLearn, v -> autoLearn = v);

        addDrawableChild(ButtonWidget.builder(Text.literal("Zapisz"), b -> { save(); close(); })
                .dimensions(width / 2 - 105, height - 28, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Wymus losowanie"), b -> { save(); Game.forceDraw(client); close(); })
                .dimensions(width / 2 + 5, height - 28, 100, 20).build());

        // prawa strona: dwie zakladki
        int rx = width / 2 + 15;
        addDrawableChild(ButtonWidget.builder(Text.literal((showMessages ? "" : "\u00a7e") + "Scoreboard"), b -> { showMessages = false; save(); client.setScreen(this); })
                .dimensions(rx, 44, 93, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal((showMessages ? "\u00a7e" : "") + "Wiadomosci"), b -> { showMessages = true; save(); client.setScreen(this); })
                .dimensions(rx + 97, 44, 93, 20).build());
        int ry = 94;
        if (!showMessages) {
            lines = Game.parseLines(client);
            for (int i = 0; i < lines.size() && i < 10; i++) {
                final Game.Line l = lines.get(i);
                boolean ign = Game.ignored(l);
                String shown = (ign ? "\u00a78" : "") + (l.text.length() > 30 ? l.text.substring(0, 30) : l.text);
                addDrawableChild(ButtonWidget.builder(Text.literal(shown), b -> { if (!Game.ignored(l)) label.setText(l.label); })
                        .dimensions(rx, ry + i * 21, 190, 20).build());
            }
        } else {
            List<Game.Msg> rec = Game.recent;
            int shownCount = 0;
            for (int i = rec.size() - 1; i >= 0 && shownCount < 10; i--, shownCount++) {
                final String t = rec.get(i).text;
                String shown = t.length() > 30 ? t.substring(0, 30) : t;
                addDrawableChild(ButtonWidget.builder(Text.literal(shown), b -> {
                    if (Game.learnFromSelected(client, t)) regex.setText(Config.I.chatRegex);
                }).dimensions(rx, ry + shownCount * 21, 190, 20).build());
            }
        }
    }

    private TextFieldWidget field(int x, int y, int w, String val, int max) {
        TextFieldWidget f = new TextFieldWidget(textRenderer, x, y, w, 18, Text.literal(""));
        f.setMaxLength(max);
        f.setText(val);
        addDrawableChild(f);
        return f;
    }

    private void save() {
        Config c = Config.I;
        c.scoreboardLabel = label.getText().trim().toLowerCase(Locale.ROOT);
        try { c.drawSeconds = Math.max(10, Math.min(86400, Integer.parseInt(seconds.getText().trim()))); } catch (Exception ignored) { }
        try { c.taxPercent = Math.max(0, Math.min(95, Double.parseDouble(tax.getText().trim().replace(',', '.')))); } catch (Exception ignored) { }
        try { c.minPlayers = Math.max(1, Integer.parseInt(minPl.getText().trim())); } catch (Exception ignored) { }
        if (!payCmd.getText().isBlank()) c.payCommand = payCmd.getText().trim();
        c.ignoreWords = ignore.getText().trim();
        if (!regex.getText().isBlank()) c.chatRegex = regex.getText();
        c.enabled = enabled; c.autoPayout = auto; c.requireScoreboard = req; c.hud = hud;
        c.autoDetect = autoDet; c.autoLearn = autoLearn;
        Config.save();
        if (Game.phase == Game.Phase.IDLE) Game.resetTimer();
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        super.render(ctx, mouseX, mouseY, delta);
        int x = width / 2 - 205;
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("\u00a76\u00a7lHAZARD - ustawienia"), width / 2, 12, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Nazwa linijki z kasa (albo kliknij po prawej):"), x, 33, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Czas losowania (s)      Podatek (%)"), x, 67, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Min. graczy             Komenda wyplaty"), x, 101, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Pomijaj linijki ze slowami (np. vpln):"), x, 135, 0xFFFFFFFF);
        ctx.drawTextWithShadow(textRenderer, Text.literal("Wzor wiadomosci o przelewie (uczy sie sam):"), x, 169, 0xFFFFFFFF);
        int rx = width / 2 + 15;
        ctx.drawTextWithShadow(textRenderer, Text.literal(showMessages
                ? "\u00a7eKliknij wiadomosc o przelewie od gracza:"
                : "\u00a7eKliknij linijke z Twoja kasa (szare = pomijane):"), rx, 70, 0xFFFFFFFF);
        if (!showMessages && lines.isEmpty())
            ctx.drawTextWithShadow(textRenderer, Text.literal("\u00a7cBrak scoreboarda (wejdz na serwer)"), rx, 96, 0xFFFFFFFF);
        if (showMessages && Game.recent.isEmpty())
            ctx.drawTextWithShadow(textRenderer, Text.literal("\u00a77Brak wiadomosci - popros kogos o /pay"), rx, 96, 0xFFFFFFFF);
        Double b = Game.lastBalance;
        ctx.drawTextWithShadow(textRenderer, Text.literal(b == null ? "\u00a7cSaldo: nie wykryto" : "\u00a7aSaldo wykryte: " + Util.fmt(b) + "$"),
                rx, height - 50, 0xFFFFFFFF);
    }

    @Override
    public void close() { client.setScreen(parent); }
}
