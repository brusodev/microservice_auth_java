package com.miraluh.authservice;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.URI;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.rate-limit.capacity=3",
                "app.rate-limit.refill-period=1m",
                "app.rate-limit.key-prefix=rl-test",
                "management.health.mail.enabled=false"
        }
)
@Import(TestcontainersConfiguration.class)
class RateLimitIntegrationTest {

    @Autowired
    private TestRestTemplate rest;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void loginReturns429AfterExceedingTheLimit() {
        Map<String, String> body = Map.of("email", "limited@miraluh.dev", "password", "whatever123");

        for (int i = 0; i < 3; i++) {
            ResponseEntity<Map> response = rest.postForEntity("/api/auth/login", body, Map.class);
            assertThat(response.getStatusCode())
                    .as("request %d must pass the rate limiter", i + 1)
                    .isEqualTo(HttpStatus.UNAUTHORIZED);
        }

        ResponseEntity<Map> blocked = rest.postForEntity("/api/auth/login", body, Map.class);
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(blocked.getHeaders().getFirst("Retry-After")).isNotBlank();
        assertThat(blocked.getBody().get("status")).isEqualTo(429);
    }

    @Test
    void rateLimitDoesNotAffectOtherEndpoints() {
        // /api/users/me is not rate limited; repeated calls only yield 401.
        for (int i = 0; i < 5; i++) {
            ResponseEntity<Map> response = rest.getForEntity("/api/users/me", Map.class);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        }
    }

    @Test
    void spoofedForwardedForHeaderCannotBypassTheLimit() {
        // trust-forwarded-for defaults to false, so a forged X-Forwarded-For per request
        // must NOT grant a fresh bucket. Uses /register to key on a different path.
        Map<String, String> body = Map.of(
                "email", "xff@miraluh.dev", "password", "whatever123", "name", "X");

        HttpStatus lastStatus = null;
        for (int i = 0; i < 6; i++) {
            HttpHeaders headers = new HttpHeaders();
            headers.add("X-Forwarded-For", "10.0.0." + i); // different fake IP each time
            ResponseEntity<Map> response = rest.exchange(
                    "/api/auth/register", HttpMethod.POST, new HttpEntity<>(body, headers), Map.class);
            lastStatus = HttpStatus.valueOf(response.getStatusCode().value());
        }
        assertThat(lastStatus)
                .as("spoofed XFF must not bypass the limiter")
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }

    @Test
    void urlEncodedPathCannotBypassTheLimit() {
        // POST /api/auth/%6Cogin decodes to /login and is routed there; the limiter
        // must recognize it as the same limited path and count it against the bucket.
        Map<String, String> body = Map.of("email", "enc@miraluh.dev", "password", "whatever123");
        URI encoded = URI.create(rest.getRootUri() + "/api/auth/%6Cogin");

        HttpStatus lastStatus = null;
        for (int i = 0; i < 6; i++) {
            ResponseEntity<Map> response = rest.postForEntity(encoded, body, Map.class);
            lastStatus = HttpStatus.valueOf(response.getStatusCode().value());
        }
        assertThat(lastStatus)
                .as("URL-encoded path must be rate limited like the decoded one")
                .isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    }
}
