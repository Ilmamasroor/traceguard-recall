package ai.traceguard.trust;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;

/**
 * Two fingerprints per item. The raw hash separates a clean file from a copy with a hidden
 * instruction; the normalised hash still links the two, so a reviewer sees both.
 */
public record Fingerprint(String rawHash, String normHash, String locatorHash, int hiddenChars) {

    public static Fingerprint of(String locator, String text) {
        String unixText = text.replace("\r\n", "\n");
        return new Fingerprint(sha256(unixText), sha256(normalise(unixText)),
                sha256(normaliseLocator(locator)), countHidden(unixText));
    }

    /** Unicode NFKC, hidden characters removed, trailing spaces trimmed. */
    public static String normalise(String text) {
        StringBuilder visible = new StringBuilder(text.length());
        text.codePoints().filter(c -> !isHidden(c)).forEach(visible::appendCodePoint);
        return Normalizer.normalize(visible, Normalizer.Form.NFKC)
                .replace("\r\n", "\n").replaceAll("[ \\t]+\\n", "\n").strip();
    }

    public static String normaliseLocator(String locator) {
        String s = locator.strip();
        int fragment = s.indexOf('#');
        if (s.startsWith("http") && fragment > 0) s = s.substring(0, fragment);
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    /** Zero-width, bidirectional, tag and variation-selector characters. */
    static boolean isHidden(int c) {
        return Character.getType(c) == Character.FORMAT
                || (c >= 0xFE00 && c <= 0xFE0F) || (c >= 0xE0100 && c <= 0xE01EF)
                || (c >= 0xE0000 && c <= 0xE007F);
    }

    static int countHidden(String text) {
        return (int) text.codePoints().filter(Fingerprint::isHidden).count();
    }

    public static String sha256(String text) {
        return "sha256:" + HexFormat.of().formatHex(sha256Bytes(text.getBytes(StandardCharsets.UTF_8)));
    }

    public static byte[] sha256Bytes(byte[]... parts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (byte[] part : parts) digest.update(part);
            return digest.digest();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
