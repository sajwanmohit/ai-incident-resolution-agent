package com.mohit.aiagent.controller;

import com.mohit.aiagent.config.SecurityConfig;
import com.mohit.aiagent.service.LocalLlmManager;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(LlmAdminController.class)
@Import(SecurityConfig.class)
class LlmAdminControllerTest {
    @Autowired MockMvc mockMvc;
    @MockBean LocalLlmManager localLlmManager;
    @MockBean JwtDecoder jwtDecoder;

    @Test
    void requiresIncidentAdminRoleToStopModel() throws Exception {
        mockMvc.perform(post("/api/admin/llm/stop"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/admin/llm/stop")
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_INCIDENT_USER"))))
                .andExpect(status().isForbidden());

        when(localLlmManager.stopModel(LocalLlmManager.DEFAULT_MODEL_NAME)).thenReturn(true);
        mockMvc.perform(post("/api/admin/llm/stop")
                        .with(jwt()
                                .jwt(token -> token.claim("application", "INCIDENT_AGENT")
                                        .claim("roles", List.of("INCIDENT_ADMIN")))
                                .authorities(new SimpleGrantedAuthority("ROLE_INCIDENT_ADMIN"))))
                .andExpect(status().isOk());
    }
}
