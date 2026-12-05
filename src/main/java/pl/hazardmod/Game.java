package pl.hazardmod;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.sound.PositionedSoundInstance;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.scoreboard.*;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Cala logika: wykrywanie wplat, pula, losowanie, animacja ruletki, wyplata, auto-nauka. */
public final class Game {
    private Game() { }

    public enum Phase { IDLE, SPINNING, RESULT }

    public static final int N = 24; // liczba pol na tasmie ruletki (powtarza sie w kolko)

    public static final LinkedHashMap<String, Double> entries = new LinkedHashMap<>();
    private static final LinkedHashMap<String, Double> queued = new LinkedHashMap<>();
    private static final List<Pending> pending = new ArrayList<>();
    private static final List<double[]> confirmedRecent = new ArrayList<>(); // {tick, kwota}
    private static final ArrayDeque<Snap> history = new ArrayDeque<>();
    private static final List<double[]> unexplained = new ArrayList<>();     // {tick, wzrost}
    public static final List<Msg> recent = new ArrayList<>();
    private static final Random rnd = new Random();

    public static Phase phase = Phase.IDLE;
    public static long nextDrawMs;
    public static double scroll = 0;          // pozycja tasmy (w polach)
    public static Double lastBalance = null;
    public static long lastTickMs = 0;        // kiedy wskaznik minal ostatnie pole (blysk)

    // losowanie
    public static Map<String, Double> snapshot = new LinkedHashMap<>();
    public static String[] spinRing;
    public static String winner;
    public static double prize, snapshotTotal;
    public static long lastWinMs = 0;
    public static String lastBanner = "";
    private static long spinStartMs, spinDurMs, resultUntilMs;
    private static double spinFrom, spinTo;
    private static int lastPointerIdx = -1;
    private static long tick = 0;
    private static Double prevBal = null;
    private static double lastIncrease = Double.NaN;
    private static long lastIncreaseTick = -100000;
    private static int lastCountdown = -1;
    private static boolean warnedNoBoard = false;

    static class Pending { String name; double amount; long startTick; long expireTick; }
    static class Snap { long tick; Double bal; Map<String, Double> all; }
    public static class Msg { public long tick; public String text; }
    public static class Line { public String text, label; public double value = Double.NaN; }

    // ===== start =====
    public static void init() {
        Config.load();
        loadState();
        resetTimer();
    }

    public static void resetTimer() { nextDrawMs = System.currentTimeMillis() + Math.max(10, Config.I.drawSeconds) * 1000L; }

    // ===== zapis puli =====
    private static Path stateFile() { return FabricLoader.getInstance().getConfigDir().resolve("hazardmod-state.json"); }
    private static void saveState() {
        try { Files.writeString(stateFile(), new Gson().toJson(entries)); } catch (Exception ignored) { }
    }
    private static void loadState() {
        try {
            if (!Files.exists(stateFile())) return;
            Map<String, Double> m = new Gson().fromJson(Files.readString(stateFile()), new TypeToken<LinkedHashMap<String, Double>>() { }.getType());
            if (m != null) entries.putAll(m);
        } catch (Exception ignored) { }
    }

    // ===== scoreboard =====
    private static final Pattern MONEY = Pattern.compile("[0-9][0-9.,\\s]*[kKmMbB]?");

    /** Rozbija sidebar na linijki: tekst, nazwa (to przed liczba) i wartosc (liczba z TEKSTU linijki, nie prawy czerwony wynik). */
    public static List<Line> parseLines(MinecraftClient mc) {
        List<Line> out = new ArrayList<>();
        if (mc.world == null) return out;
        Scoreboard sb = mc.world.getScoreboard();
        ScoreboardObjective obj = sb.getObjectiveForSlot(ScoreboardDisplaySlot.SIDEBAR);
        if (obj == null) return out;
        for (ScoreboardEntry e : sb.getScoreboardEntries(obj)) {
            Team team = sb.getScoreHolderTeam(e.owner());
            String text = Util.strip(Team.decorateName(team, e.name()).getString()).trim();
            text = Util.stripIgnored(text, Config.I.ignoreWords);
            if (text.isEmpty()) continue;
            Line l = new Line();
            l.text = text;
            Matcher m = MONEY.matcher(text);
            if (m.find()) {
                l.value = Util.parseMoney(m.group().trim());
                String before = text.substring(0, m.start()).replaceAll("[\\s:>\u00bb|$]+$", "").trim().toLowerCase(Locale.ROOT);
                if (before.isEmpty()) before = text.replaceAll("[0-9.,\\s]+", "").toLowerCase(Locale.ROOT).trim();
                l.label = before;
            } else l.label = text.toLowerCase(Locale.ROOT);
            out.add(l);
        }
        return out;
    }

    /** Czy linijka jest na liscie ignorowanych (np. VPLN)? */
    public static boolean ignored(Line l) { return ignored(l.text); }
    public static boolean ignored(String text) {
        String t = text.toLowerCase(Locale.ROOT);
        for (String w : Config.I.ignoreWords.split(",")) {
            w = w.trim().toLowerCase(Locale.ROOT);
            if (!w.isEmpty() && t.contains(w)) return true;
        }
        return false;
    }

    private static Double pickBalance(List<Line> ls) {
        String want = Config.I.scoreboardLabel == null ? "" : Config.I.scoreboardLabel.trim().toLowerCase(Locale.ROOT);
        if (want.isEmpty()) return null;
        for (Line l : ls) {
            if (ignored(l) || Double.isNaN(l.value)) continue;
            if (l.label.contains(want)) return l.value;
        }
        return null;
    }

    // ===== tick (20x/s) =====
    public static void onTick(MinecraftClient mc) {
        if (mc.player == null || mc.world == null) return;
        tick++;
        List<Line> ls = parseLines(mc);
        Double bal = pickBalance(ls);
        Map<String, Double> all = new HashMap<>();
        for (Line l : ls) if (!Double.isNaN(l.value) && !ignored(l)) all.putIfAbsent(l.label, l.value);
        lastBalance = bal;
        Snap s = new Snap(); s.tick = tick; s.bal = bal; s.all = all;
        history.addLast(s);
        while (!history.isEmpty() && tick - history.peekFirst().tick > 100) history.removeFirst();
        if (bal != null && prevBal != null && bal - prevBal >= 0.01) {
            unexplained.add(new double[]{tick, bal - prevBal});
            lastIncrease = bal - prevBal;
            lastIncreaseTick = tick;
        }
        prevBal = bal;
        if (bal != null) warnedNoBoard = false;
        confirmedRecent.removeIf(c -> tick - c[0] > 100);
        evaluatePending(mc);
        processUnexplained(mc);
        if (!Config.I.enabled) return;
        long now = System.currentTimeMillis();
        if (phase == Phase.IDLE) {
            scroll += 0.01;
            int left = (int) ((nextDrawMs - now + 999) / 1000);
            if (!entries.isEmpty() && left >= 1 && left <= 5) {
                if (left != lastCountdown) { lastCountdown = left; snd(SoundEvents.BLOCK_NOTE_BLOCK_HAT, 0.9f + (5 - left) * 0.18f); }
            } else lastCountdown = -1;
            if (now >= nextDrawMs) {
                if (entries.isEmpty()) resetTimer();
                else if (entries.size() < Config.I.minPlayers) {
                    chat(mc, "&6[Hazard] &eZa malo graczy w puli (" + entries.size() + "/" + Config.I.minPlayers + "), losowanie przesuniete.");
                    resetTimer();
                } else startSpin(mc);
            }
        } else updateSpin(mc);
    }

    // ===== wiadomosc z czatu =====
    public static void onChat(MinecraftClient mc, String raw) {
        String text = Util.strip(raw).trim();
        if (text.isEmpty()) return;
        Msg m0 = new Msg(); m0.tick = tick; m0.text = text;
        recent.add(m0);
        while (recent.size() > 40) recent.remove(0);
        if (!Config.I.enabled) return;
        Matcher m = Config.I.pattern().matcher(text);
        if (!m.find()) return;
        int ag = Config.I.amountGroup, ng = Config.I.nickGroup;
        if (m.groupCount() < Math.max(ag, ng)) return;
        double amount = Util.parseMoney(m.group(ag));
        String payer = m.group(ng);
        if (Double.isNaN(amount) || amount <= 0 || payer == null) return;
        Pending p = new Pending();
        p.name = payer; p.amount = amount; p.startTick = tick; p.expireTick = tick + 160;
        pending.add(p);
        evaluatePending(mc);
    }

    private static boolean checkMoneyLine(double amount) {
        if (lastBalance == null || history.isEmpty() || history.peekFirst().bal == null) return false;
        double delta = lastBalance - history.peekFirst().bal;
        for (double[] c : confirmedRecent) delta -= c[1];
        return delta >= amount - 0.011;
    }

    /** Szuka linijki scoreboarda (poza ignorowanymi, np. VPLN), ktora wzrosla dokladnie o te kwote. */
    private static String detectLine(double amount) {
        if (history.isEmpty()) return null;
        Snap oldest = history.peekFirst(), cur = history.peekLast();
        String found = null;
        for (Map.Entry<String, Double> e : cur.all.entrySet()) {
            Double was = oldest.all.get(e.getKey());
            if (was == null) continue;
            double delta = e.getValue() - was;
            if (Math.abs(delta - amount) < 0.011) {
                if (found != null) return null; // niejednoznaczne
                found = e.getKey();
            }
        }
        return found;
    }

    private static void evaluatePending(MinecraftClient mc) {
        if (pending.isEmpty()) return;
        Iterator<Pending> it = pending.iterator();
        while (it.hasNext()) {
            Pending p = it.next();
            boolean ok;
            if (!Config.I.requireScoreboard) ok = true;
            else if (history.isEmpty()) ok = false;
            else {
                ok = checkMoneyLine(p.amount);
                if (!ok && Config.I.autoDetect && tick - p.startTick >= 4) {
                    String found = detectLine(p.amount);
                    if (found != null && !found.equals(Config.I.scoreboardLabel == null ? "" : Config.I.scoreboardLabel.trim().toLowerCase(Locale.ROOT))) {
                        Config.I.scoreboardLabel = found;
                        Config.save();
                        chat(mc, "&a[Hazard] &7Wykrylem linijke z kasa na scoreboardzie: &f" + found + " &8(pomijam: " + Config.I.ignoreWords + ")");
                        ok = true;
                    }
                }
            }
            if (ok) { it.remove(); confirm(mc, p.name, p.amount); }
            else if (tick > p.expireTick) {
                it.remove();
                if (lastBalance == null && !warnedNoBoard) {
                    warnedNoBoard = true;
                    chat(mc, "&c[Hazard] Nie widze Twojej kasy na scoreboardzie - wcisnij U i kliknij linijke z kasa.");
                } else {
                    chat(mc, "&c[Hazard] Przelew od " + p.name + " (" + Util.fmt(p.amount) + "$) nie pokrywa sie z zadna linijka kasy - pomijam.");
                }
            }
        }
    }

    // ===== auto-nauka wygladu wiadomosci o przelewie =====
    private static void processUnexplained(MinecraftClient mc) {
        if (unexplained.isEmpty()) return;
        Iterator<double[]> it = unexplained.iterator();
        while (it.hasNext()) {
            double[] u = it.next();
            if (tick - u[0] < 20) continue;
            it.remove();
            if (!Config.I.autoLearn || !Config.I.enabled) continue;
            boolean covered = false;
            for (double[] c : confirmedRecent) if (Math.abs(c[1] - u[1]) < 0.011) covered = true;
            for (Pending p : pending) if (Math.abs(p.amount - u[1]) < 0.011) covered = true;
            if (covered) continue;
            for (int i = recent.size() - 1; i >= 0; i--) {
                Msg r = recent.get(i);
                if (tick - r.tick > 160) break;
                Util.Learned L = Util.learn(r.text, u[1], n -> isOnline(mc, n), selfName(mc), true);
                if (L != null) {
                    applyLearned(mc, L, "automatycznie");
                    confirm(mc, L.nick, L.amount);
                    break;
                }
            }
        }
    }

    private static boolean isOnline(MinecraftClient mc, String name) {
        return mc.getNetworkHandler() != null && mc.getNetworkHandler().getPlayerListEntry(name) != null;
    }

    private static String selfName(MinecraftClient mc) { return mc.player == null ? null : mc.player.getName().getString(); }

    private static void applyLearned(MinecraftClient mc, Util.Learned L, String how) {
        Config.I.chatRegex = L.regex;
        Config.I.amountGroup = L.amountGroup;
        Config.I.nickGroup = L.nickGroup;
        Config.save();
        chat(mc, "&a[Hazard] &7Nauczylem sie formatu przelewu (" + how + "): kwota &f" + Util.fmt(L.amount) + "$ &7od &f" + L.nick);
    }

    /** Uzytkownik kliknal w menu wiadomosc, ktora wyglada jak informacja o przelewie. */
    public static boolean learnFromSelected(MinecraftClient mc, String msg) {
        double hint = tick - lastIncreaseTick <= 1200 ? lastIncrease : Double.NaN;
        Util.Learned L = Util.learn(msg, hint, n -> isOnline(mc, n), selfName(mc), false);
        if (L == null && !Double.isNaN(hint)) L = Util.learn(msg, Double.NaN, n -> isOnline(mc, n), selfName(mc), false);
        if (L == null) {
            chat(mc, "&c[Hazard] Nie moge znalezc w tej wiadomosci kwoty i nicku. Wybierz inna albo wpisz wzor recznie.");
            return false;
        }
        applyLearned(mc, L, "z wybranej wiadomosci");
        return true;
    }

    private static void confirm(MinecraftClient mc, String name, double amount) {
        confirmedRecent.add(new double[]{tick, amount});
        if (phase == Phase.SPINNING) queued.merge(name, amount, Double::sum);
        else entries.merge(name, amount, Double::sum);
        saveState();
        Map<String, Double> cur = phase == Phase.SPINNING ? queued : entries;
        double total = 0; for (double v : cur.values()) total += v;
        double chance = total <= 0 ? 0 : cur.get(name) / total * 100.0;
        double pr = total * (100 - Config.I.taxPercent) / 100.0;
        chat(mc, "&8&m                                        ");
        chat(mc, "  &6&l\u2605 HAZARD &8\u00bb &e" + name + " &7wplaca &a+" + Util.fmt(amount) + "$");
        chat(mc, "  &7Jego szansa: &a" + Util.pct(chance) + "% &8| &7Wklad: &e" + Util.fmt(cur.get(name)) + "$");
        chat(mc, "  &7Pula: &6" + Util.fmt(total) + "$ &8(&7wygrana: &a" + Util.fmt(pr) + "$&8)");
        chat(mc, "&8&m                                        ");
        mc.inGameHud.setTitleTicks(3, 35, 8);
        mc.inGameHud.setTitle(Text.literal("\u00a7a\u00a7l+" + Util.fmt(amount) + "$"));
        mc.inGameHud.setSubtitle(Text.literal("\u00a77" + name + " \u00a78| \u00a7eszansa " + Util.pct(chance) + "%"));
        snd(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.3f);
        snd(SoundEvents.BLOCK_NOTE_BLOCK_BELL, 1.6f);
    }

    // ===== losowanie =====
    private static void startSpin(MinecraftClient mc) {
        snapshot = new LinkedHashMap<>(entries);
        double total = 0; for (double v : snapshot.values()) total += v;
        snapshotTotal = total;
        double r = rnd.nextDouble() * total, acc = 0;
        winner = null;
        for (Map.Entry<String, Double> e : snapshot.entrySet()) {
            acc += e.getValue();
            if (r < acc) { winner = e.getKey(); break; }
        }
        if (winner == null) winner = snapshot.keySet().iterator().next();
        prize = Math.floor(total * (100 - Config.I.taxPercent) / 100.0 * 100.0) / 100.0;
        spinRing = buildRing(snapshot, winner);
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < N; i++) if (winner.equals(spinRing[i])) idx.add(i);
        int target = idx.get(rnd.nextInt(idx.size()));
        double off = (rnd.nextDouble() - 0.5) * 0.8;               // gdzie w polu zatrzyma sie wskaznik
        double from = ((scroll % N) + N) % N;
        double want = target + off;
        double add = ((want - from) % N + N) % N;
        spinFrom = from;
        spinTo = from + N * 3 + add;                               // minimum 3 pelne okrazenia
        scroll = from;
        spinStartMs = System.currentTimeMillis();
        spinDurMs = Math.max(4, Config.I.spinSeconds) * 1000L;
        lastPointerIdx = -1;
        phase = Phase.SPINNING;
        chat(mc, "&6[Hazard] &eStart losowania! Pula: &a" + Util.fmt(total) + "$ &8| &7graczy: &b" + snapshot.size());
        mc.inGameHud.setTitleTicks(5, 40, 10);
        mc.inGameHud.setTitle(Text.literal("\u00a76\u00a7lRULETKA!"));
        mc.inGameHud.setSubtitle(Text.literal("\u00a77Pula: \u00a7a" + Util.fmt(total) + "$"));
        snd(SoundEvents.ENTITY_FIREWORK_ROCKET_LAUNCH, 0.8f);
        if (mc.currentScreen == null) mc.setScreen(new RouletteScreen());
    }

    /** Wolane z ticku i z kazdej klatki ekranu - animacja zalezy od czasu, nie od klatek. */
    public static void updateSpin(MinecraftClient mc) {
        long now = System.currentTimeMillis();
        if (phase == Phase.SPINNING) {
            double p = Math.min(1.0, (now - spinStartMs) / (double) spinDurMs);
            double ease = 1.0 - Math.pow(1.0 - p, 4.0);
            scroll = spinFrom + (spinTo - spinFrom) * ease;
            int idx = pointerIndex();
            if (idx != lastPointerIdx) {
                lastPointerIdx = idx;
                lastTickMs = now;
                snd(SoundEvents.BLOCK_NOTE_BLOCK_HAT, 0.7f + (float) p * 1.2f);
            }
            if (p >= 1.0) finishSpin(mc);
        } else if (phase == Phase.RESULT && now >= resultUntilMs) {
            phase = Phase.IDLE;
            spinRing = null;
            resetTimer();
        }
    }

    public static int pointerIndex() { return Math.floorMod((int) Math.round(scroll), N); }

    /** Postep rozkrecania 0..1 (do efektow na koncu). */
    public static double spinProgress() {
        if (phase != Phase.SPINNING) return phase == Phase.RESULT ? 1.0 : 0.0;
        return Math.min(1.0, (System.currentTimeMillis() - spinStartMs) / (double) spinDurMs);
    }

    private static void finishSpin(MinecraftClient mc) {
        phase = Phase.RESULT;
        long now = System.currentTimeMillis();
        resultUntilMs = now + 8000;
        lastWinMs = now;
        lastBanner = winner + " wygrywa " + Util.fmt(prize) + "$";
        entries.clear();
        entries.putAll(queued);
        queued.clear();
        saveState();
        double chance = snapshotTotal <= 0 ? 0 : snapshot.get(winner) / snapshotTotal * 100.0;
        chat(mc, "&6[Hazard] &eGracz &a" + winner + " &ewygrywa &a" + Util.fmt(prize) + "$ &e(szansa " + Util.pct(chance)
                + "%, pula " + Util.fmt(snapshotTotal) + "$)");
        mc.inGameHud.setTitleTicks(5, 80, 20);
        mc.inGameHud.setTitle(Text.literal("\u00a76\u00a7l\u2605 " + winner + " \u2605"));
        mc.inGameHud.setSubtitle(Text.literal("\u00a7awygrywa " + Util.fmt(prize) + "$"));
        snd(SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, 1.0f);
        snd(SoundEvents.ENTITY_PLAYER_LEVELUP, 1.0f);
        payout(mc);
    }

    private static void payout(MinecraftClient mc) {
        if (!Config.I.autoPayout || prize <= 0 || mc.player == null) return;
        if (winner.equalsIgnoreCase(mc.player.getName().getString())) {
            chat(mc, "&6[Hazard] &eWygral wlasciciel kasyna - wyplata niepotrzebna.");
            return;
        }
        if (lastBalance != null && lastBalance < prize - 0.001) {
            chat(mc, "&c[Hazard] Masz za malo kasy (" + Util.fmt(lastBalance) + "$) na wyplate " + Util.fmt(prize) + "$ dla " + winner + "! Wyplac recznie.");
            return;
        }
        String cmd = Config.I.payCommand.replace("{gracz}", winner).replace("{kwota}", String.format(Locale.ROOT, "%.2f", prize));
        if (cmd.startsWith("/")) cmd = cmd.substring(1);
        final String fc = cmd;
        mc.execute(() -> { if (mc.getNetworkHandler() != null) mc.getNetworkHandler().sendChatCommand(fc); });
        chat(mc, "&6[Hazard] &7Wyplacam: &f/" + fc);
    }

    public static void forceDraw(MinecraftClient mc) {
        if (phase == Phase.IDLE && !entries.isEmpty()) startSpin(mc);
    }

    // ===== tasma: N pol, liczba pol gracza ~ jego szansa =====
    public static String[] buildRing(Map<String, Double> m, String mustContain) {
        List<String> names = new ArrayList<>(m.keySet());
        names.sort((a, b) -> Double.compare(m.get(b), m.get(a)));
        if (names.size() > N) {
            names = new ArrayList<>(names.subList(0, N));
            if (mustContain != null && !names.contains(mustContain)) names.set(N - 1, mustContain);
        }
        int n = names.size();
        double total = 0; for (String s : names) total += m.get(s);
        int[] seg = new int[n]; double[] ideal = new double[n]; int sum = 0;
        for (int i = 0; i < n; i++) {
            ideal[i] = m.get(names.get(i)) / total * N;
            seg[i] = Math.max(1, (int) Math.floor(ideal[i]));
            sum += seg[i];
        }
        while (sum > N) {
            int best = -1; double bd = Double.MAX_VALUE;
            for (int i = 0; i < n; i++) if (seg[i] > 1 && ideal[i] - seg[i] < bd) { bd = ideal[i] - seg[i]; best = i; }
            if (best < 0) break;
            seg[best]--; sum--;
        }
        while (sum < N) {
            int best = 0; double bd = -Double.MAX_VALUE;
            for (int i = 0; i < n; i++) if (ideal[i] - seg[i] > bd) { bd = ideal[i] - seg[i]; best = i; }
            seg[best]++; sum++;
        }
        List<String> flat = new ArrayList<>();
        for (int i = 0; i < n; i++) for (int k = 0; k < seg[i]; k++) flat.add(names.get(i));
        long seed = 17;
        for (String s : names) seed = seed * 31 + s.hashCode();
        Collections.shuffle(flat, new Random(seed));
        for (int pass = 0; pass < 3; pass++)
            for (int i = 0; i < N; i++) {
                int j = (i + 1) % N;
                if (flat.get(i).equals(flat.get(j))) {
                    for (int k = 0; k < N; k++) {
                        if (!flat.get(k).equals(flat.get(i)) && !flat.get(k).equals(flat.get((j + 1) % N))
                                && !flat.get((k + 1) % N).equals(flat.get(i)) && !flat.get((k + N - 1) % N).equals(flat.get(i))) {
                            Collections.swap(flat, j, k);
                            break;
                        }
                    }
                }
            }
        return flat.toArray(new String[0]);
    }

    public static String[] displayRing() {
        if ((phase == Phase.SPINNING || phase == Phase.RESULT) && spinRing != null) return spinRing;
        if (entries.isEmpty()) return null;
        return buildRing(entries, null);
    }

    public static Map<String, Double> displayMap() {
        return (phase == Phase.SPINNING || phase == Phase.RESULT) && spinRing != null ? snapshot : entries;
    }

    // ===== pomocnicze =====
    public static void chat(MinecraftClient mc, String s) {
        if (mc.player != null) mc.player.sendMessage(Text.literal(s.replace('&', '\u00a7')), false);
    }

    public static void snd(SoundEvent e, float pitch) {
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.getSoundManager().play(PositionedSoundInstance.master(e, pitch, 0.8f));
    }

    public static void snd(RegistryEntry<SoundEvent> e, float pitch) { snd(e.value(), pitch); }
}
