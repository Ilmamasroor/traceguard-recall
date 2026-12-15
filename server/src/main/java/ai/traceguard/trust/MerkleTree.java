package ai.traceguard.trust;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** Merkle tree as in RFC 6962: leaves are hashed with prefix 0x00 and inner nodes with 0x01. */
public final class MerkleTree {
    private MerkleTree() {}

    public static byte[] leafHash(String entry) {
        return Fingerprint.sha256Bytes(new byte[]{0}, entry.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] node(byte[] left, byte[] right) {
        return Fingerprint.sha256Bytes(new byte[]{1}, left, right);
    }

    public static byte[] root(List<byte[]> leaves) {
        if (leaves.isEmpty()) return Fingerprint.sha256Bytes();
        if (leaves.size() == 1) return leaves.getFirst();
        int k = split(leaves.size());
        return node(root(leaves.subList(0, k)), root(leaves.subList(k, leaves.size())));
    }

    /** The sibling hashes needed to rebuild the root from one leaf, lowest level first. */
    public static List<byte[]> proof(List<byte[]> leaves, int index) {
        if (index < 0 || index >= leaves.size()) throw new IllegalArgumentException("No such entry");
        if (leaves.size() == 1) return new ArrayList<>();
        int k = split(leaves.size());
        List<byte[]> path;
        if (index < k) {
            path = proof(leaves.subList(0, k), index);
            path.add(root(leaves.subList(k, leaves.size())));
        } else {
            path = proof(leaves.subList(k, leaves.size()), index - k);
            path.add(root(leaves.subList(0, k)));
        }
        return path;
    }

    public static boolean verify(byte[] leaf, long index, long size, List<byte[]> path, byte[] expectedRoot) {
        if (index < 0 || index >= size) return false;
        long fn = index, sn = size - 1;
        byte[] hash = leaf;
        for (byte[] sibling : path) {
            if (sn == 0) return false;
            if ((fn & 1) == 1 || fn == sn) {
                hash = node(sibling, hash);
                while ((fn & 1) == 0 && fn != 0) { fn >>= 1; sn >>= 1; }
            } else {
                hash = node(hash, sibling);
            }
            fn >>= 1;
            sn >>= 1;
        }
        return sn == 0 && Arrays.equals(hash, expectedRoot);
    }

    private static int split(int size) {
        return Integer.highestOneBit(size - 1);
    }

    public static String hex(byte[] bytes) { return HexFormat.of().formatHex(bytes); }

    public static byte[] unhex(String hex) { return HexFormat.of().parseHex(hex); }
}
