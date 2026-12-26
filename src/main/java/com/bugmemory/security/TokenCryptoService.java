package com.bugmemory.security;

import com.bugmemory.config.BugMemoryProperties;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Service;

/**
 * Encrypts and decrypts stored least-privilege GitHub tokens at rest using
 * AES-256-GCM keyed from {@code BUGMEMORY_TOKEN_MASTER_KEY}.
 */
@Service
public class TokenCryptoService {

    private static final String VERSION_PREFIX = "v1:";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final SecretKey masterKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public TokenCryptoService(BugMemoryProperties properties) {
        String rawMaster = properties.security().tokenMasterKey();
        if (rawMaster == null || rawMaster.isBlank()) {
            this.masterKey = null;
        } else {
            this.masterKey = deriveAes256Key(rawMaster.trim());
        }
    }

    public boolean isConfigured() {
        return masterKey != null;
    }

    public String encrypt(String plaintextToken) {
        if (plaintextToken == null || plaintextToken.isBlank()) {
            return null;
        }
        if (masterKey == null) {
            throw new IllegalStateException("BUGMEMORY_TOKEN_MASTER_KEY must be set to encrypt tokens at rest");
        }
        try {
            byte[] iv = new byte[GCM_IV_BYTES];
            secureRandom.nextBytes(iv);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plaintextToken.trim().getBytes(StandardCharsets.UTF_8));

            ByteBuffer combined = ByteBuffer.allocate(iv.length + ciphertext.length);
            combined.put(iv);
            combined.put(ciphertext);
            return VERSION_PREFIX + Base64.getEncoder().encodeToString(combined.array());
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to encrypt token", ex);
        }
    }

    public String decrypt(String encryptedToken) {
        if (encryptedToken == null || encryptedToken.isBlank()) {
            return null;
        }
        if (masterKey == null) {
            throw new IllegalStateException("BUGMEMORY_TOKEN_MASTER_KEY must be set to decrypt stored tokens");
        }
        if (!encryptedToken.startsWith(VERSION_PREFIX)) {
            throw new IllegalArgumentException("Unsupported encrypted token format");
        }
        try {
            byte[] decoded = Base64.getDecoder().decode(encryptedToken.substring(VERSION_PREFIX.length()));
            if (decoded.length <= GCM_IV_BYTES) {
                throw new IllegalArgumentException("Corrupted encrypted token payload");
            }
            byte[] iv = new byte[GCM_IV_BYTES];
            byte[] ciphertext = new byte[decoded.length - GCM_IV_BYTES];
            System.arraycopy(decoded, 0, iv, 0, GCM_IV_BYTES);
            System.arraycopy(decoded, GCM_IV_BYTES, ciphertext, 0, ciphertext.length);

            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] plaintext = cipher.doFinal(ciphertext);
            return new String(plaintext, StandardCharsets.UTF_8);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to decrypt token (tampered or wrong master key)", ex);
        }
    }

    private static SecretKey deriveAes256Key(String secret) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            byte[] keyBytes = sha256.digest(secret.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(keyBytes, "AES");
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
