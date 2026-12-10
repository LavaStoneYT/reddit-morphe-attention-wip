package app.morphe.extension.reddit.trigger;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Word-boundary Aho–Corasick over a conservative lane and an obfuscation-recovery lane. */
public final class TriggerLexicon {
    private record Rule(char tier, String group, String source) {}
    private record Hit(Rule rule, int from, int to) {}
    private record Output(Rule rule, int length) {}
    private static final class Node {
        final Map<Character, Node> edges = new HashMap<>();
        final List<Output> terminal = new ArrayList<>();
        Node fail, nextOutput;
    }
    private static final class Holder {
        static final TriggerLexicon INSTANCE = new TriggerLexicon(TriggerLexiconData.CHUNKS);
    }

    /** The worker calls this method; do not invoke from UI code. */
    public static TriggerLexicon bundled() { return Holder.INSTANCE; }

    private final Node exact, fuzzy;
    private final List<Rule> rules;

    TriggerLexicon(String[] chunks) {
        List<Rule> parsed = new ArrayList<>();
        for (String chunk : chunks) {
            for (String line : chunk.split("\n")) {
                if (line.isEmpty()) continue;
                String[] columns = line.split("\t", 3);
                parsed.add(new Rule(columns[0].charAt(0), columns[1], columns[2]));
            }
        }
        rules = List.copyOf(parsed);
        exact = build(rules, false);
        fuzzy = build(rules, true);
    }

    public boolean hides(String value) {
        return !value.isEmpty() && (hides(exact, normalize(value, false))
                || hides(fuzzy, normalize(value, true)));
    }

    private static boolean hides(Node root, String text) {
        List<Hit> hits = hits(root, text);
        if (hits.isEmpty()) return false;
        BitSet allowed = new BitSet(text.length());
        for (Hit hit : hits) if (hit.rule.tier == 'A') allowed.set(hit.from, hit.to);
        List<Hit> weak = new ArrayList<>();
        for (Hit hit : hits) {
            if (hit.rule.tier == 'A' || allowed.nextClearBit(hit.from) >= hit.to) continue;
            if (hit.rule.tier == 'E') return true;
            // Distinct signals at distinct, non-overlapping positions. Two inflections,
            // or a keyword nested in a template, aren't independent evidence.
            for (Hit previous : weak) {
                if (!previous.rule.group.equals(hit.rule.group)
                        && (previous.to <= hit.from || hit.to <= previous.from)) return true;
            }
            weak.add(hit);
        }
        return false;
    }

    /** Test every entry as evidence even when the policy correctly requires a second weak hit. */
    List<String> brokenEntriesForTest() {
        List<String> broken = new ArrayList<>();
        for (Rule rule : rules) {
            if (hits(exact, normalize(rule.source, false)).stream().noneMatch(h -> h.rule == rule)) {
                broken.add(rule.source);
            }
        }
        return broken;
    }

    int sizeForTest() { return rules.size(); }

    private static Node build(List<Rule> rules, boolean obfuscated) {
        Node root = new Node();
        root.fail = root;
        for (Rule rule : rules) {
            String key = normalize(rule.source, obfuscated);
            if (key.isEmpty()) throw new IllegalArgumentException("Empty normalized lexicon rule");
            Node n = root;
            for (int i = 0; i < key.length(); i++) {
                n = n.edges.computeIfAbsent(key.charAt(i), ignored -> new Node());
            }
            n.terminal.add(new Output(rule, key.length()));
        }
        ArrayDeque<Node> queue = new ArrayDeque<>();
        for (Node child : root.edges.values()) { child.fail = root; queue.add(child); }
        while (!queue.isEmpty()) {
            Node n = queue.remove();
            n.edges.forEach((c, t) -> {
                Node f = n.fail;
                while (f != root && !f.edges.containsKey(c)) f = f.fail;
                t.fail = f.edges.getOrDefault(c, root);
                t.nextOutput = t.fail.terminal.isEmpty() ? t.fail.nextOutput : t.fail;
                queue.add(t);
            });
        }
        return root;
    }

    private static List<Hit> hits(Node root, String text) {
        Node node = root;
        List<Hit> hits = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            while (node != root && !node.edges.containsKey(c)) node = node.fail;
            node = node.edges.getOrDefault(c, root);
            int end = i + 1;
            if (!boundary(text, end)) continue;
            for (Node out = node; out != null; out = out.nextOutput) {
                for (Output entry : out.terminal) {
                    int start = end - entry.length;
                    if (boundary(text, start)) hits.add(new Hit(entry.rule, start, end));
                }
            }
        }
        return hits;
    }

    private static boolean boundary(String s, int p) {
        if (p == 0 || p == s.length()) return true;
        int left = s.codePointBefore(p), right = s.codePointAt(p);
        // No whitespace between words in these scripts: match curated multi-character units.
        return !word(left) || !word(right) || unspaced(left) || unspaced(right);
    }

    private static boolean unspaced(int c) {
        return switch (Character.UnicodeScript.of(c)) {
            case HAN, HIRAGANA, KATAKANA, THAI -> true;
            default -> false;
        };
    }

    private static boolean word(int c) {
        int type = Character.getType(c);
        return Character.isLetterOrDigit(c) || type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK || type == Character.ENCLOSING_MARK;
    }

    static String normalize(String text, boolean obfuscated) {
        // Keep Indic, Thai and kana spelling intact. Strip Latin accents and Arabic vowel marks.
        String raw = Normalizer.normalize(text, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT);
        StringBuilder b = new StringBuilder(raw.length());
        Character.UnicodeScript base = Character.UnicodeScript.COMMON;
        boolean mixed = hasLatin(raw);
        for (int i = 0; i < raw.length();) {
            int c = raw.codePointAt(i);
            i += Character.charCount(c);
            int type = Character.getType(c);
            if (type == Character.FORMAT || c == 0xfe0e || c == 0xfe0f || c == 0x034f
                    || (c >= 0x1f3fb && c <= 0x1f3ff) || c == 0x0640) continue;
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK) {
                if (base != Character.UnicodeScript.LATIN && base != Character.UnicodeScript.ARABIC) {
                    b.appendCodePoint(c);
                }
                continue;
            }
            if (Character.isLetter(c)) base = Character.UnicodeScript.of(c);
            String emoji = switch (c) {
                case 0x1f351 -> "emoj peach";
                case 0x1f346 -> "emoj eggplant";
                case 0x1f4a6 -> "emoj splash";
                case 0x1f444 -> "emoj lips";
                case 0x1f51e -> "emoj adultonly";
                default -> null;
            };
            if (emoji != null) {
                b.append(' ').append(emoji).append(' ');
                continue;
            }
            if (obfuscated && mixed) c = fold(c);
            if (word(c)) {
                b.appendCodePoint(c);
            } else if (!(obfuscated && ".-_·‧•*".indexOf(c) >= 0 && b.length() != 0
                    && word(b.codePointBefore(b.length())) && i < raw.length() && word(raw.codePointAt(i)))) {
                b.append(' ');
            }
        }
        String normalized = b.toString().trim().replaceAll(" +", " ");
        if (!obfuscated) return normalized;
        String[] tokens = normalized.split(" ");
        b.setLength(0);
        for (int i = 0; i < tokens.length;) {
            int end = i;
            while (end < tokens.length && tokens[end].matches("[a-z0-9]")) end++;
            if (b.length() != 0) b.append(' ');
            if (end - i >= 3) {
                for (; i < end; i++) appendDedup(b, tokens[i]);
            } else {
                appendDedup(b, tokens[i++]);
            }
        }
        return b.toString();
    }

    private static void appendDedup(StringBuilder b, String s) {
        char previous = b.length() == 0 ? 0 : b.charAt(b.length() - 1);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != previous || c < 'a' || c > 'z') b.append(c);
            previous = c;
        }
    }

    private static boolean hasLatin(String raw) {
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= 'a' && c <= 'z') return true;
        }
        return false;
    }

    private static int fold(int c) {
        return switch (c) {
            case '0', 'о', 'ο' -> 'o';
            case '1', 'і', 'ι', 'ı', '!' -> 'i';
            case '2', 'ƶ' -> 'z';
            case '3', 'е', 'ε', '€' -> 'e';
            case '4', '@', 'а', 'α' -> 'a';
            case '5', '$', 'ѕ' -> 's';
            case '6' -> 'g';
            case '7', 'τ' -> 't';
            case '8', 'в' -> 'b';
            case 'с', 'ϲ' -> 'c';
            case 'р', 'ρ' -> 'p';
            case 'х', 'χ' -> 'x';
            case 'у', 'υ' -> 'y';
            case 'к', 'κ' -> 'k';
            case 'м', 'μ' -> 'm';
            case 'н', 'η' -> 'h';
            default -> c;
        };
    }
}
