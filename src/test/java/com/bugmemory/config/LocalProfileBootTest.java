package com.bugmemory.config;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
class LocalProfileBootTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void localDemoProfileBootsServesSpaAndRunsRealSearchDetailAndAdminEndpointsWithoutDocker() throws Exception {
        // 1. React SPA forward & static index.html served cleanly at /app
        mockMvc.perform(get("/app"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/app/index.html"));

        mockMvc.perform(get("/app/index.html"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("BugMemory")));

        // 2. Authenticate via JSON httpOnly cookie login as admin
        MvcResult loginResult = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"username":"admin","password":"demo-admin-pass"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role", is("ADMIN")))
                .andReturn();
        MockHttpSession session = (MockHttpSession) loginResult.getRequest().getSession(false);

        // 3. Search real Java stack trace -> hits #42 & stale #88
        mockMvc.perform(post("/api/search")
                        .session(session)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "stackTrace": "java.lang.NullPointerException\\n\\tat com.acme.checkout.PricingService.applyDiscount(PricingService.java:84)\\n\\tat com.acme.checkout.CartController.checkout(CartController.java:51)"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.weakMatch", is(false)))
                .andExpect(jsonPath("$.matches[0].bugRecordId", is(42)))
                .andExpect(jsonPath("$.matches[1].staleFixInfo.stale", is(true)));

        // 4. Bug Detail + Verified link + Stale Fix check
        mockMvc.perform(get("/api/bugs/88").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.commitUrlVerified", is(true)))
                .andExpect(jsonPath("$.staleFixInfo.stale", is(true)));

        // 5. Admin telemetry includes Micrometer observability metrics
        mockMvc.perform(get("/api/admin/overview").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.observability.searchCount", is(1)));
    }
}
