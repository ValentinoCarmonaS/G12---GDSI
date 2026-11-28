package com.easyeat.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.oneOf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ActuatorHealthEndpointIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /actuator/health debe ser accesible públicamente sin autenticación retornando 200 UP")
    void getHealthEndpoint_whenAnonymous_shouldReturn200AndUpStatus() throws Exception {
        mockMvc.perform(get("/actuator/health")
                        .accept(MediaType.APPLICATION_JSON, MediaType.valueOf("application/vnd.spring-boot.actuator.v3+json")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    @DisplayName("GET /actuator/health para cliente anónimo no debe filtrar detalles internos de infraestructura")
    void getHealthEndpoint_whenAnonymous_shouldNotExposeInternalComponentDetails() throws Exception {
        mockMvc.perform(get("/actuator/health")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("diskSpace"))))
                .andExpect(content().string(not(containsString("db"))))
                .andExpect(content().string(not(containsString("components"))));
    }

    @Test
    @DisplayName("FR-005 / SC-004: GET /actuator/health/liveness debe ser público y retornar 200 UP sin detalles internos")
    void getLivenessProbe_whenAnonymous_shouldReturn200UpWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness")
                        .accept(MediaType.APPLICATION_JSON, MediaType.valueOf("application/vnd.spring-boot.actuator.v3+json")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(content().string(not(containsString("diskSpace"))))
                .andExpect(content().string(not(containsString("db"))))
                .andExpect(content().string(not(containsString("components"))));
    }

    @Test
    @DisplayName("FR-005 / SC-004: GET /actuator/health/readiness debe ser público y retornar 200 UP sin detalles internos")
    void getReadinessProbe_whenAnonymous_shouldReturn200UpWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness")
                        .accept(MediaType.APPLICATION_JSON, MediaType.valueOf("application/vnd.spring-boot.actuator.v3+json")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(content().string(not(containsString("diskSpace"))))
                .andExpect(content().string(not(containsString("db"))))
                .andExpect(content().string(not(containsString("components"))));
    }

    @Test
    @DisplayName("FR-005 / D-05: GET /actuator/metrics no debe quedar expuesto públicamente")
    void getMetricsEndpoint_whenAnonymous_shouldNotBePubliclyExposed() throws Exception {
        mockMvc.perform(get("/actuator/metrics")
                        .accept(MediaType.APPLICATION_JSON))
                .andExpect(status().is(is(oneOf(401, 404))));
    }
}

