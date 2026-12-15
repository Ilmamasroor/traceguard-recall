package ai.traceguard.core;

import ai.traceguard.trust.Fingerprint;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compares code by its changed lines, so links do not depend on commit IDs or line numbers. */
final class Lines {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_@][A-Za-z0-9_./:@-]{4,}[A-Za-z0-9_]");

    private Lines() {}

    /** Hashes of meaningful lines. If a change only has trivial lines such as "}", all of them count. */
    static Set<String> hashes(List<String> lines) {
        Set<String> meaningful = new LinkedHashSet<>(), all = new LinkedHashSet<>();
        for (String line : lines) {
            if (line.length() < 2) continue;
            String code = line.substring(1).strip().replaceAll("\\s+", " ");
            if (code.isEmpty()) continue;
            String hash = Fingerprint.sha256(line.charAt(0) + code).substring(7, 39);
            all.add(hash);
            if (code.chars().filter(Character::isLetterOrDigit).count() >= 4) meaningful.add(hash);
        }
        return meaningful.isEmpty() ? all : meaningful;
    }

    static String hunkHash(List<String> lines) {
        return Fingerprint.sha256(String.join("\n", lines.stream().map(String::stripTrailing).toList()));
    }

    /** URLs, package names, identifiers and similar. Ordinary words are left out. */
    static Set<String> distinctiveTokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        Matcher matcher = TOKEN.matcher(text);
        while (matcher.find()) {
            String token = matcher.group();
            if (isDistinctive(token)) tokens.add(token);
        }
        return tokens;
    }

    private static boolean isDistinctive(String token) {
        boolean letter = false, mark = false, innerCapital = false;
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            letter |= Character.isLetter(c);
            mark |= Character.isDigit(c) || "_./:@-".indexOf(c) >= 0;
            innerCapital |= i > 0 && Character.isUpperCase(c) && Character.isLowerCase(token.charAt(i - 1));
        }
        return letter && (mark || innerCapital);
    }
}
