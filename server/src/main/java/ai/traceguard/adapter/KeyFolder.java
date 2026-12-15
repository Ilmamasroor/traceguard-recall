package ai.traceguard.adapter;

import ai.traceguard.trust.Ed25519;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

/** Reads keys/orgs/NAME.pub, keys/private/NAME.key and keys/log.pub. */
public final class KeyFolder {
    private final Path folder;

    public KeyFolder(Path folder) { this.folder = folder; }

    public PrivateKey privateKey(String name) { return Ed25519.privateKey(read(folder.resolve("private").resolve(name + ".key"))); }

    public PublicKey logKey() { return Ed25519.publicKey(read(folder.resolve("log.pub"))); }

    public Map<String, PublicKey> orgKeys() {
        try (Stream<Path> files = Files.list(folder.resolve("orgs"))) {
            Map<String, PublicKey> keys = new HashMap<>();
            for (Path file : files.filter(f -> f.toString().endsWith(".pub")).toList()) {
                keys.put(file.getFileName().toString().replaceFirst("\\.pub$", ""), Ed25519.publicKey(read(file)));
            }
            return keys;
        } catch (IOException e) {
            throw new UncheckedIOException("No keys found. Run: node scripts/keys.mjs", e);
        }
    }

    private static String read(Path file) {
        try {
            return Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Missing key file " + file + ". Run: node scripts/keys.mjs", e);
        }
    }
}
