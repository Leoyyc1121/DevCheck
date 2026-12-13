package edu.devcheck.contracts;

import javax.crypto.*;
import javax.crypto.spec.*;
import java.security.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Ephemeral launcher secret. Authenticate the backend, then bind the encrypted header to one POST. */
public final class ModelSession {
    public static final String ENV = "DEV_CHECK_SESSION_SECRET";
    private static final SecureRandom RNG = new SecureRandom();
    private static final Base64.Encoder ENCODE = Base64.getUrlEncoder().withoutPadding();
    private final byte[] secret;

    public ModelSession(String encoded) {
        secret = Base64.getUrlDecoder().decode(encoded);
        if (secret.length != 32) throw new IllegalArgumentException();
    }

    public static String nonce() { return ENCODE.encodeToString(RNG.generateSeed(32)); }

    public String proof(String challenge) throws GeneralSecurityException {
        if (!challenge.matches("[a-zA-Z0-9_-]{43}")) throw new GeneralSecurityException();
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret,"HmacSHA256"));
        return ENCODE.encodeToString(mac.doFinal(("devcheck:"+challenge).getBytes(UTF_8)));
    }

    private Cipher cipher(int mode, byte[] iv, String binding) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,new SecretKeySpec(secret,"AES"),new GCMParameterSpec(128,iv));
        c.updateAAD(binding.getBytes(UTF_8));
        return c;
    }

    public String seal(String binding, String key) throws GeneralSecurityException {
        byte[] iv = RNG.generateSeed(12);
        byte[] body = cipher(Cipher.ENCRYPT_MODE,iv,binding).doFinal(key.getBytes(UTF_8));
        return ENCODE.encodeToString(iv)+"."+ENCODE.encodeToString(body);
    }

    public String open(String binding, String header) throws GeneralSecurityException {
        if (!header.matches("[a-zA-Z0-9_-]{16}\\.[a-zA-Z0-9_-]{23,3000}")) throw new GeneralSecurityException();
        byte[] iv = Base64.getUrlDecoder().decode(header.substring(0,16));
        return new String(cipher(Cipher.DECRYPT_MODE,iv,binding)
                .doFinal(Base64.getUrlDecoder().decode(header.substring(17))),UTF_8);
    }
}
