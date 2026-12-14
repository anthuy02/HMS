package com.team12.hms.web.controller;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:tc:postgresql:17-alpine:///hms_auth_http_test")
@ActiveProfiles("test")
class AuthHttpErrorIntegrationTest {
    @Autowired private TestRestTemplate http;

    @Test
    void realHttpPreservesErrorsAndAdminSession() {
        http.getRestTemplate().setRequestFactory(new JdkClientHttpRequestFactory());
        var login = request(HttpMethod.POST, "/auth/login", null,
                """
                {"username":"admin01","password":"Hotel@2026"}
                """);
        assertThat(login.getStatusCode().value()).isEqualTo(200);
        String token = login.getBody().path("token").asText();
        String bearer = "Bearer " + token;
        String missingUser = "/auth/users/" + UUID.randomUUID();

        assertError(request(HttpMethod.POST, "/auth/users", bearer, "{"), 400, "INVALID_REQUEST_BODY");
        assertError(request(HttpMethod.PUT, missingUser + "/password", bearer, "{\"password\":\"Hotel@2026\"}"),
                404, "ENTITY_NOT_FOUND");
        assertError(request(HttpMethod.PUT, missingUser, bearer, "{\"role\":\"MANAGER\"}"), 404, "ENTITY_NOT_FOUND");
        assertError(request(HttpMethod.PATCH, "/auth/users/not-a-uuid/toggle-active", bearer, null),
                400, "INVALID_REQUEST_PARAMETER");
        assertError(request(HttpMethod.GET, "/auth/me", "Bearer not-a-token", null), 401, "AUTH_UNAUTHORIZED");

        var unmatchedRoute = request(HttpMethod.GET, "/auth/users/nonexistent-route/missing", bearer, null);
        assertThat(unmatchedRoute.getStatusCode().value()).isEqualTo(404);
        // Only internal ERROR dispatch receives the exception to the authorization rules.
        assertError(request(HttpMethod.GET, "/error", null, null), 401, "AUTH_UNAUTHORIZED");
        assertThat(request(HttpMethod.GET, "/auth/me", "bearer " + token, null).getStatusCode().value()).isEqualTo(200);
    }

    private ResponseEntity<JsonNode> request(HttpMethod method, String path, String bearer, String body) {
        HttpHeaders headers = new HttpHeaders();
        if (bearer != null) headers.set(HttpHeaders.AUTHORIZATION, bearer);
        if (body != null) headers.setContentType(MediaType.APPLICATION_JSON);
        return http.exchange(path, method, new HttpEntity<>(body, headers), JsonNode.class);
    }

    private static void assertError(ResponseEntity<JsonNode> response, int status, String code) {
        assertThat(response.getStatusCode().value()).isEqualTo(status);
        assertThat(response.getBody().path("status").asInt()).isEqualTo(status);
        assertThat(response.getBody().path("code").asText()).isEqualTo(code);
    }
}
