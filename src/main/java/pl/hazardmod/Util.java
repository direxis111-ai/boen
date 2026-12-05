package pl.hazardmod;

import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Util {
    private Util() { }

    /** Zamienia "1 234,50", "$10.00", "1.5k", "2m" na liczbe. NaN gdy sie nie da. */
    public static double parseMoney(String s) {
        if (s == null) return Double.NaN;
        s = s.trim().toLowerCase(Locale.ROOT);
        double mult = 1;
        if (s.endsWith("k")) { mult = 1e3; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("m")) { mult = 1e6; s = s.substring(0, s.length() - 1); }
        else if (s.endsWith("b")) { mult = 1e9; s = s.substring(0, s.length() - 1); }
        s = s.replaceAll("[^0-9.,]", "");
        if (s.isEmpty()) return Double.NaN;
        int lc = s.lastIndexOf(','), ld = s.lastIndexOf('.');
        if (lc >= 0 && ld >= 0) {
            char dec = lc > ld ? ',' : '.';
            char th = dec == ',' ? '.' : ',';
            s = s.replace(String.valueOf(th), "").replace(dec, '.');
        } else if (lc >= 0 || ld >= 0) {
            char sep = lc >= 0 ? ',' : '.';
            int last = s.lastIndexOf(sep);
            int cnt = 0;
            for (char ch : s.toCharArray()) if (ch == sep) cnt++;
            int after = s.length() - last - 1;
            if (cnt > 1 || (after == 3 && !s.startsWith("0"))) s = s.replace(String.valueOf(sep), "");
            else s = s.replace(sep, '.');
        }
        try { return Double.parseDouble(s) * mult; } catch (NumberFormatException e) { return Double.NaN; }
    }

    public static String fmt(double d) {
        return String.format(Locale.ROOT, "%,.2f", d).replace(',', ' ');
    }

    public static String pct(double d) { return String.format(Locale.ROOT, "%.1f", d); }

    public static String time(long sec) {
        sec = Math.max(0, sec);
        return String.format(Locale.ROOT, "%d:%02d", sec / 60, sec % 60);
    }

    /** Usuwa kody kolorow typu §a oraz &a. */
    public static String strip(String s) {
        return s == null ? "" : s.replaceAll("(?i)[\u00a7][0-9a-fk-or]", "");
    }

    // ===== automatyczne uczenie wygladu wiadomosci o przelewie =====
    public static class Learned {
        public String regex;
        public int amountGroup, nickGroup;
        public double amount;
        public String nick;
    }

    private static final String AMT = "([0-9][0-9.,]*(?:[ \\u00a0][0-9]{3}[0-9.,]*)*[kKmMbB]?)";
    private static final String NICK = "([A-Za-z0-9_]{3,16})";
    private static final Pattern NUM = Pattern.compile("(?<![A-Za-z0-9_])[0-9][0-9.,]*(?:[ \\u00a0][0-9]{3}[0-9.,]*)*[kKmMbB]?(?![A-Za-z0-9_])");
    private static final Pattern WORD = Pattern.compile("(?<![A-Za-z0-9_])[A-Za-z0-9_]{3,16}(?![A-Za-z0-9_])");
    private static final Pattern FROM = Pattern.compile("(?i)(?<![A-Za-z0-9_])(?:od|from|by|przez)\\s+([A-Za-z0-9_]{3,16})(?![A-Za-z0-9_])");

    private static String lit(String s) {
        if (s.isEmpty()) return "";
        if (s.trim().isEmpty()) return "\\s*";
        StringBuilder sb = new StringBuilder();
        if (Character.isWhitespace(s.charAt(0))) sb.append("\\s*");
        String[] parts = s.trim().split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) sb.append("\\s+");
            sb.append(Pattern.quote(parts[i]));
        }
        if (Character.isWhitespace(s.charAt(s.length() - 1))) sb.append("\\s*");
        return sb.toString();
    }

    /**
     * Z przykladowej wiadomosci ("Otrzymano $10.00 od Nick") buduje wzor, ktory ja rozpoznaje.
     * hint = kwota, o ktora wzroslo saldo (NaN gdy nieznana). Nick = gracz online albo slowo po "od/from/by".
     */
    public static Learned learn(String msg, double hint, Predicate<String> isPlayer, String self, boolean strict) {
        msg = strip(msg).trim();
        int ns = -1, ne = -1;
        Matcher nm = NUM.matcher(msg);
        while (nm.find()) {
            double v = parseMoney(nm.group());
            if (Double.isNaN(v) || v <= 0) continue;
            if (!Double.isNaN(hint) && Math.abs(v - hint) > 0.011) continue;
            ns = nm.start(); ne = nm.end();
            break;
        }
        if (ns < 0) return null;
        int ks = -1, ke = -1;
        Matcher wm = WORD.matcher(msg);
        while (wm.find()) {
            if (wm.start() < ne && wm.end() > ns) continue;
            String w = wm.group();
            if (self != null && w.equalsIgnoreCase(self)) continue;
            if (isPlayer.test(w)) { ks = wm.start(); ke = wm.end(); break; }
        }
        if (ks < 0 && !strict) {
            Matcher fm = FROM.matcher(msg);
            if (fm.find() && (self == null || !fm.group(1).equalsIgnoreCase(self))) { ks = fm.start(1); ke = fm.end(1); }
        }
        if (ks < 0 || (ks < ne && ke > ns)) return null;
        boolean numFirst = ns < ks;
        int first = Math.min(ns, ks);
        int start = 0;
        int arrow = msg.lastIndexOf('\u00bb', first);
        if (arrow >= 0) start = arrow + 1;
        String regex;
        if (numFirst) regex = lit(msg.substring(start, ns)) + AMT + lit(msg.substring(ne, ks)) + NICK;
        else regex = lit(msg.substring(start, ks)) + NICK + lit(msg.substring(ke, ns)) + AMT;
        Learned L = new Learned();
        L.regex = regex;
        L.amountGroup = numFirst ? 1 : 2;
        L.nickGroup = numFirst ? 2 : 1;
        L.amount = parseMoney(msg.substring(ns, ne));
        L.nick = msg.substring(ks, ke);
        // sprawdzenie: czy wzor faktycznie wyciaga to samo z tej wiadomosci
        try {
            Matcher t = Pattern.compile(regex, Pattern.CASE_INSENSITIVE).matcher(msg);
            if (!t.find()) return null;
            if (Math.abs(parseMoney(t.group(L.amountGroup)) - L.amount) > 0.011 || !t.group(L.nickGroup).equals(L.nick)) return null;
        } catch (Exception e) { return null; }
        return L;
    }

    /**
     * Wycina z linijki scoreboarda czesc z ignorowana waluta (np. vpln), zostawiajac reszte.
     * "Kasa 1 234$ | 50vpln" -> "Kasa 1 234$". Cala linijka tylko z vpln -> pusty tekst.
     */
    public static String stripIgnored(String text, String ignoreWords) {
        if (ignoreWords == null) return text;
        for (String w : ignoreWords.split(",")) {
            w = w.trim();
            if (w.isEmpty()) continue;
            String lw = w.toLowerCase(Locale.ROOT);
            if (!text.toLowerCase(Locale.ROOT).contains(lw)) continue;
            // 1) segmenty rozdzielone | / \u2502 \u2022 - wyrzuc te, w ktorych jest slowo
            String[] segs = text.split("\\s*[|/\u2502\u2022]\\s*");
            if (segs.length > 1) {
                StringBuilder sb = new StringBuilder();
                for (String s : segs) {
                    if (s.toLowerCase(Locale.ROOT).contains(lw)) continue;
                    if (sb.length() > 0) sb.append(" | ");
                    sb.append(s);
                }
                text = sb.toString();
            }
            // 2) bez separatora: "50 vpln", "50vpln", "vpln: 50"
            String q = Pattern.quote(w);
            text = text.replaceAll("(?i)[0-9][0-9.,\\s]*[kKmMbB]?\\s*" + q, " ");
            text = text.replaceAll("(?i)" + q + "\\s*[:=]?\\s*[0-9][0-9.,\\s]*[kKmMbB]?", " ");
            text = text.replaceAll("(?i)" + q, " ");
            text = text.replaceAll("\\s{2,}", " ").trim();
        }
        return text;
    }
}
