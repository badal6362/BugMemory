package com.bugmemory;

import static org.assertj.core.api.Assertions.assertThat;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.security.TokenCryptoService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class BugMemoryApplicationTests {

    @Autowired
    private BugMemoryProperties properties;

    @Autowired
    private TokenCryptoService tokenCryptoService;

    @Test
    void contextLoadsWithSecuritySkeletonAndAllowlistDefaults() {
        assertThat(properties.github().allowedHosts()).containsExactly("api.github.com", "github.com");
        assertThat(properties.search().topK()).isEqualTo(3);
        assertThat(properties.search().rrfK()).isEqualTo(60);
        assertThat(properties.ai().dailyTokenQuota()).isEqualTo(50000);
        assertThat(tokenCryptoService.isConfigured()).isFalse();
    }
}
