package com.bugmemory.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.config.BugMemoryProperties.AiProperties;
import com.bugmemory.config.BugMemoryProperties.GitHubProperties;
import com.bugmemory.config.BugMemoryProperties.SearchProperties;
import com.bugmemory.config.BugMemoryProperties.SecurityProperties;
import java.util.List;
import org.junit.jupiter.api.Test;

class TokenCryptoServiceTest {

    private static BugMemoryProperties propsWithMasterKey(String masterKey) {
        return new BugMemoryProperties(
                new GitHubProperties("https://api.github.com", List.of("api.github.com"), "", "", 10, 16000, 12000),
                new SearchProperties(3, 60, 0.012, 1.4, 1.0, 1.0, 0.008),
                new AiProperties(50000, 3500, 500, 1536),
                new SecurityProperties(masterKey, "admin", "", "", 60, 32768, true)
        );
    }

    @Test
    void encryptsAndDecryptsTokenWithFreshIvAndDetectsTampering() {
        TokenCryptoService crypto = new TokenCryptoService(propsWithMasterKey("master-key-for-tests-only"));
        String plaintext = "ghp_1234567890abcdefghij1234567890abcd";

        String enc1 = crypto.encrypt(plaintext);
        String enc2 = crypto.encrypt(plaintext);

        assertThat(enc1).startsWith("v1:");
        assertThat(enc1).isNotEqualTo(enc2);
        assertThat(enc1).doesNotContain(plaintext);
        assertThat(crypto.decrypt(enc1)).isEqualTo(plaintext);
        assertThat(crypto.decrypt(enc2)).isEqualTo(plaintext);

        // Tamper with ciphertext
        String tampered = enc1.substring(0, enc1.length() - 2) + "AA";
        assertThatThrownBy(() -> crypto.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void refusesEncryptionWhenMasterKeyIsMissing() {
        TokenCryptoService crypto = new TokenCryptoService(propsWithMasterKey(""));
        assertThat(crypto.isConfigured()).isFalse();
        assertThatThrownBy(() -> crypto.encrypt("ghp_1234567890abcdefghij1234567890abcd"))
                .isInstanceOf(IllegalStateException.class);
    }
}
