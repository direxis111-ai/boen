package pl.hazardmod;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;

import java.util.*;

/** Ruletka: pozioma tasma z glowami graczy przesuwa sie pod zlotym wskaznikiem. */
public class RouletteScreen extends Screen {
    private static final Map<String, Identifier> SKINS = new HashMap<>();
    private static final Identifier STEVE = Identifier.ofVanilla("textures/entity/player/wide/steve.png");
    private static final int[] PALETTE = {0xFFE74C3C, 0xFF3498DB, 0xFF2ECC71, 0xFFF1C40F, 0xFF9B59B6, 0xFFE67E22,
            0xFF1ABC9C, 0xFFFF6FB5, 0xFF95A5A6, 0xFF16A085, 0xFFC0392B, 0xFF8E44AD};

    private static class Confetti { float x, y, vx, vy; int color; float life; }
    private final List<Confetti> confetti = new ArrayList<>();
    private long lastFrame = System.currentTimeMillis();
    private long confettiFor = 0;
    private double shownPool = 0;

    public RouletteScreen() { super(Text.literal("Hazard")); }

    @Override
    protected void init() {
        addDrawableChild(ButtonWidget.builder(Text.literal("Ustawienia (U)"), b -> client.setScreen(new SettingsScreen(this)))
                .dimensions(width / 2 - 105, height - 28, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("Zamknij"), b -> close())
                .dimensions(width / 2 + 5, height - 28, 100, 20).build());
    }

    @Override
    public boolean shouldPause() { return false; }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (HazardClient.openKey.matchesKey(keyCode, scanCode)) { close(); return true; }
        if (HazardClient.settingsKey.matchesKey(keyCode, scanCode)) { client.setScreen(new SettingsScreen(this)); return true; }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int color(String name) { return PALETTE[Math.floorMod(name.hashCode(), PALETTE.length)]; }

    private static int rainbow(float speed, float offset) {
        float h = ((System.currentTimeMillis() * speed) / 1000f + offset) % 1f;
        if (h < 0) h += 1f;
        return 0xFF000000 | MathHelper.hsvToRgb(h, 0.75f, 1f);
    }

    private void head(DrawContext ctx, String name, int x, int y, int size) {
        Identifier id = SKINS.get(name);
        PlayerListEntry e = client.getNetworkHandler() == null ? null : client.getNetworkHandler().getPlayerListEntry(name);
        if (e != null) { id = e.getSkinTextures().texture(); SKINS.put(name, id); }
        if (id == null) id = STEVE;
        ctx.drawTexture(RenderLayer::getGuiTextured, id, x, y, 8f, 8f, size, size, 8, 8, 64, 64);
        ctx.drawTexture(RenderLayer::getGuiTextured, id, x, y, 40f, 8f, size, size, 8, 8, 64, 64);
    }

    private void bigText(DrawContext ctx, String s, int cx, int y, float scale, int color) {
        TextRenderer tr = textRenderer;
        ctx.getMatrices().push();
        ctx.getMatrices().translate(cx, y, 0);
        ctx.getMatrices().scale(scale, scale, 1f);
        ctx.drawTextWithShadow(tr, s, -tr.getWidth(s) / 2, 0, color);
        ctx.getMatrices().pop();
    }

    private void burst(int x, int y, int count, float up) {
        for (int i = 0; i < count; i++) {
            Confetti c = new Confetti();
            c.x = x; c.y = y;
            double a = Math.random() * Math.PI * 2, sp = 60 + Math.random() * 360;
            c.vx = (float) (Math.cos(a) * sp);
            c.vy = (float) (Math.sin(a) * sp - up);
            c.color = rainbow(1f, (float) Math.random());
            c.life = 2.2f + (float) Math.random() * 2.3f;
            confetti.add(c);
        }
    }

    @Override
    public void render(DrawContext ctx, int mouseX, int mouseY, float delta) {
        MinecraftClient mc = client;
        Game.updateSpin(mc);
        super.render(ctx, mouseX, mouseY, delta);

        long now = System.currentTimeMillis();
        float dt = Math.min(0.1f, (now - lastFrame) / 1000f);
        lastFrame = now;
        boolean spin = Game.phase == Game.Phase.SPINNING;
        boolean result = Game.phase == Game.Phase.RESULT;
        double prog = Game.spinProgress();

        Map<String, Double> map = Game.displayMap();
        double total = 0; for (double v : map.values()) total += v;
        shownPool += (total - shownPool) * Math.min(1.0, dt * 6.0);
        if (Math.abs(total - shownPool) < 0.01) shownPool = total;
        double prizeNow = total * (100 - Config.I.taxPercent) / 100.0;
        long left = Math.max(0, (Game.nextDrawMs - now + 999) / 1000);

        // ===== naglowek =====
        bigText(ctx, "\u2605 RULETKA \u2605", width / 2, 8, 2.0f, rainbow(spin ? 1.5f : 0.4f, 0));
        bigText(ctx, "PULA  " + Util.fmt(shownPool) + "$", width / 2, 30, 1.6f, 0xFF55FF55);
        ctx.drawCenteredTextWithShadow(textRenderer,
                Text.literal("Do wygrania: " + Util.fmt(prizeNow) + "$   |   Podatek: " + Util.pct(Config.I.taxPercent) + "%   |   Graczy: " + map.size()),
                width / 2, 48, 0xFFFFD700);
        int bw = Math.min(300, width - 40), bx = width / 2 - bw / 2;
        ctx.fill(bx - 1, 60, bx + bw + 1, 72, 0xFF000000);
        double frac = spin || result ? 1.0 : Math.max(0, Math.min(1, left / (double) Math.max(10, Config.I.drawSeconds)));
        ctx.fill(bx, 61, bx + (int) (bw * frac), 71, rainbow(0.5f, 0.0f));
        String tt = spin ? "LOSOWANIE TRWA..." : result ? "WYNIK" : "Losowanie za " + Util.time(left);
        ctx.drawCenteredTextWithShadow(textRenderer, Text.literal(tt), width / 2, 62, 0xFF000000);

        // ===== tasma =====
        int cellW = Math.max(46, Math.min(64, width / 12));
        int sh = cellW + 24;
        int sy = Math.max(96, height / 2 - sh / 2 - 10);
        int cx = width / 2;
        ctx.fill(0, sy - 12, width, sy + sh + 12, 0xD0000000);
        // swiecace lampki gora/dol
        for (int x = 4; x < width; x += 12) {
            boolean on = ((x / 12) + now / (spin ? 70 : 220)) % 3 != 0;
            int col = on ? rainbow(spin ? 2f : 0.4f, x / (float) width) : 0xFF333333;
            ctx.fill(x, sy - 9, x + 4, sy - 5, col);
            ctx.fill(x, sy + sh + 5, x + 4, sy + sh + 9, col);
        }

        String[] ring = Game.displayRing();
        int ptr = Game.pointerIndex();
        double wob = spin && prog > 0.8 ? Math.sin(now / 35.0) * (1.0 - prog) * 6.0 : 0;
        if (ring == null) {
            ctx.fill(0, sy, width, sy + sh, 0x40222222);
            bigText(ctx, "Brak graczy", cx, sy + sh / 2 - 12, 1.8f, 0xFFAAAAAA);
            ctx.drawCenteredTextWithShadow(textRenderer, Text.literal("Gdy ktos Ci przeleje kase, wpadnie do puli"), cx, sy + sh / 2 + 8, 0xFF888888);
        } else {
            ctx.enableScissor(0, sy, width, sy + sh);
            int vis = width / cellW / 2 + 3;
            int base = (int) Math.floor(Game.scroll);
            for (int i = base - vis; i <= base + vis + 1; i++) {
                String nm = ring[Math.floorMod(i, Game.N)];
                double dx = (i - Game.scroll) * cellW;
                int x = cx + (int) dx;
                double dist = Math.abs(dx) / cellW;
                boolean center = i == Math.round(Game.scroll);
                int xl = x - cellW / 2, xr = x + cellW / 2;
                int bc = color(nm);
                ctx.fill(xl + 1, sy, xr - 1, sy + sh, (bc & 0xFFFFFF) | 0x48000000);
                ctx.fill(xl + 1, sy + sh - 5, xr - 1, sy + sh, bc);
                double scale = 1.0 + 0.5 * Math.max(0, 1.0 - dist);
                int size = (int) ((cellW - 14) * scale);
                int hy = sy + (sh - 5) / 2 - size / 2;
                if (result && nm.equals(Game.winner) && center) {
                    int g = rainbow(4f, 0f);
                    ctx.fill(xl - 3, sy - 3, xr + 3, sy + sh + 3, g);
                    ctx.fill(xl + 1, sy + 1, xr - 1, sy + sh - 1, 0xFF101010);
                    ctx.fill(xl + 1, sy + 1, xr - 1, sy + sh - 1, (bc & 0xFFFFFF) | 0x70000000);
                }
                head(ctx, nm, x - size / 2, hy, size);
            }
            ctx.disableScissor();
        }
        // wygaszanie krawedzi
        int fw = width / 4;
        for (int i = 0; i < fw; i += 4) {
            int a = (int) (235 * (1.0 - i / (double) fw));
            ctx.fill(i, sy, i + 4, sy + sh, a << 24);
            ctx.fill(width - i - 4, sy, width - i, sy + sh, a << 24);
        }
        // wskaznik
        float flash = Math.max(0f, 1f - (now - Game.lastTickMs) / 140f);
        int px = cx + (int) wob;
        int pulse = (int) (Math.sin(now / 150.0) * 30 + 40);
        int glowA = Math.min(255, pulse + (int) (flash * 120));
        ctx.fill(px - cellW / 2, sy, px + cellW / 2, sy + sh, (glowA << 24) | 0xFFD700);
        ctx.fill(px - 1, sy - 14, px + 2, sy + sh + 14, 0xFFFFD700);
        for (int i = 0; i < 10; i++) {
            ctx.fill(px - (10 - i), sy - 22 + i * 2, px + (10 - i) + 1, sy - 20 + i * 2, 0xFFFFD700);
            ctx.fill(px - (10 - i), sy + sh + 22 - i * 2 - 2, px + (10 - i) + 1, sy + sh + 22 - i * 2, 0xFFFFD700);
        }

        // nazwa gracza pod wskaznikiem
        if (ring != null && (spin || result)) {
            String cur = ring[ptr];
            bigText(ctx, cur, cx, sy + sh + 18, result ? 1.9f : 1.4f, result ? rainbow(3f, 0) : 0xFFFFFFFF);
        }
        // odliczanie 5..1
        if (!spin && !result && !map.isEmpty() && left >= 1 && left <= 5) {
            float f = (now % 1000) / 1000f;
            bigText(ctx, String.valueOf(left), cx, sy + sh / 2 - 16, 3.0f + (1f - f) * 1.2f, 0xFFFF5555);
        }

        // ===== pasek szans (kolory graczy) =====
        List<Map.Entry<String, Double>> sorted = new ArrayList<>(map.entrySet());
        sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
        int by2 = sy + sh + 42;
        int sw = Math.min(width - 60, 460), sx = cx - sw / 2;
        if (total > 0) {
            ctx.fill(sx - 1, by2 - 1, sx + sw + 1, by2 + 9, 0xFF000000);
            double accx = 0;
            for (Map.Entry<String, Double> e : sorted) {
                int w1 = (int) Math.round(e.getValue() / total * sw);
                int x0 = sx + (int) accx;
                ctx.fill(x0, by2, Math.min(sx + sw, x0 + w1), by2 + 8, color(e.getKey()));
                accx += e.getValue() / total * sw;
            }
        }
        // ===== lista graczy w kolumnach =====
        int cols = Math.max(1, Math.min(4, (width - 30) / 150));
        int colW = (width - 30) / cols;
        int ly = by2 + 16;
        int rows = Math.max(1, (height - 36 - ly) / 22);
        for (int i = 0; i < sorted.size() && i < rows * cols; i++) {
            Map.Entry<String, Double> e = sorted.get(i);
            int col = i / rows, row = i % rows;
            int x = 15 + col * colW, y = ly + row * 22;
            double ch = total <= 0 ? 0 : e.getValue() / total * 100.0;
            boolean w = result && e.getKey().equals(Game.winner);
            ctx.fill(x, y, x + colW - 6, y + 20, w ? 0x90FFD700 : 0x50000000);
            ctx.fill(x, y, x + 3, y + 20, color(e.getKey()));
            head(ctx, e.getKey(), x + 6, y + 2, 16);
            ctx.drawTextWithShadow(textRenderer, e.getKey(), x + 26, y + 2, 0xFFFFFFFF);
            ctx.drawTextWithShadow(textRenderer, Util.fmt(e.getValue()) + "$", x + 26, y + 11, 0xFFAAAAAA);
            String cs = Util.pct(ch) + "%";
            ctx.drawTextWithShadow(textRenderer, cs, x + colW - 10 - textRenderer.getWidth(cs), y + 6, 0xFF55FF55);
        }
        Double bal = Game.lastBalance;
        ctx.drawTextWithShadow(textRenderer,
                Text.literal(bal == null ? "\u00a7cScoreboard: nie widze linijki kasy \u2013 wcisnij U"
                        : "\u00a77Twoje saldo: \u00a7a" + Util.fmt(bal) + "$"), 8, height - 22, 0xFFFFFFFF);

        // ===== konfetti: dzialka z dwoch stron po wygranej =====
        if (result && confettiFor != Game.lastWinMs) {
            confettiFor = Game.lastWinMs;
            burst(10, height, 160, 520);
            burst(width - 10, height, 160, 520);
            burst(cx, sy + sh / 2, 120, 160);
            Game.snd(SoundEvents.ENTITY_FIREWORK_ROCKET_BLAST, 1.0f);
        }
        if (result) {
            bigText(ctx, "\u2605 " + Game.lastBanner + " \u2605", cx, 78 - 0, 1.2f, rainbow(3f, 0));
            if (Math.random() < 0.06) burst((int) (Math.random() * width), -5, 25, 0);
        }
        Iterator<Confetti> it = confetti.iterator();
        while (it.hasNext()) {
            Confetti c = it.next();
            c.life -= dt;
            if (c.life <= 0) { it.remove(); continue; }
            c.vy += 420f * dt; c.vx *= 0.995f;
            c.x += c.vx * dt; c.y += c.vy * dt;
            ctx.fill((int) c.x, (int) c.y, (int) c.x + 3, (int) c.y + 3, c.color);
        }
    }
}
