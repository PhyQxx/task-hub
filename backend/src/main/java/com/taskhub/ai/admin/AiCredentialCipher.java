package com.taskhub.ai.admin;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Splits secret material from configuration DTOs. Never store a key in plaintext. */
final class AiCredentialCipher {
    private final SecretKeySpec key;
    private final SecureRandom random = new SecureRandom();

    AiCredentialCipher(String configuredKey) {
        byte[] decoded;
        try { decoded = Base64.getDecoder().decode(configuredKey.strip()); }
        catch (IllegalArgumentException invalid) { decoded = new byte[0]; }
        key = decoded.length == 32 ? new SecretKeySpec(decoded, "AES") : null;
        Arrays.fill(decoded, (byte) 0);
    }

    boolean writable() { return key != null; }

    String encrypt(String value, String scope) {
        if (!writable()) throw new IllegalArgumentException("Secret storage is not configured");
        try {
            byte[] iv = new byte[12];
            random.nextBytes(iv);
            byte[] ciphertext = cipher(Cipher.ENCRYPT_MODE, iv, scope).doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] bytes = Arrays.copyOf(iv, iv.length + ciphertext.length);
            System.arraycopy(ciphertext, 0, bytes, iv.length, ciphertext.length);
            return Base64.getEncoder().encodeToString(bytes);
        } catch (GeneralSecurityException e) { throw new IllegalArgumentException("Secret storage is unavailable"); }
    }

    String decrypt(String value, String scope) {
        if (!writable() || value == null) return "";
        try {
            byte[] bytes = Base64.getDecoder().decode(value);
            if (bytes.length < 29 || bytes.length > 540) return "";
            return new String(cipher(Cipher.DECRYPT_MODE, Arrays.copyOf(bytes, 12), scope)
                .doFinal(bytes, 12, bytes.length - 12), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException invalid) { return ""; }
    }

    private Cipher cipher(int mode, byte[] iv, String scope) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, key, new GCMParameterSpec(128, iv));
        c.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return c;
    }
}
