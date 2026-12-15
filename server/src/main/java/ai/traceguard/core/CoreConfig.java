package ai.traceguard.core;

import java.security.PrivateKey;
import java.security.PublicKey;
import java.util.Map;

/**
 * @param orgKeys   public keys of every organisation this one trusts, including itself
 * @param threshold how many different organisations must sign before an advisory is valid
 */
public record CoreConfig(String orgId, PrivateKey orgKey, Map<String, PublicKey> orgKeys, int threshold,
                         PublicKey logKey, String adminToken) {
    public CoreConfig {
        if (!orgKeys.containsKey(orgId)) throw new IllegalArgumentException("orgKeys must include " + orgId);
        if (threshold < 1 || threshold > orgKeys.size()) throw new IllegalArgumentException("Bad signature threshold");
        if (adminToken == null || adminToken.length() < 8) throw new IllegalArgumentException("Set a longer admin token");
        orgKeys = Map.copyOf(orgKeys);
    }
}
