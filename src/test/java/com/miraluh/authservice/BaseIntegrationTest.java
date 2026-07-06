package com.miraluh.authservice;

import com.miraluh.authservice.auth.dto.TokenResponse;
import com.miraluh.authservice.token.RefreshTokenRepository;
import com.miraluh.authservice.user.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "app.rate-limit.capacity=1000",
                // JavaMailSender is mocked; the actuator mail health indicator needs a real JavaMailSenderImpl
                "management.health.mail.enabled=false"
        }
)
@Import(TestcontainersConfiguration.class)
public abstract class BaseIntegrationTest {

    @Autowired
    protected TestRestTemplate rest;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected RefreshTokenRepository refreshTokenRepository;

    @MockitoBean
    protected JavaMailSender mailSender;

    protected ResponseEntity<Map> registerRaw(String email, String password, String name) {
        return rest.postForEntity("/api/auth/register",
                Map.of("email", email, "password", password, "name", name), Map.class);
    }

    protected void register(String email, String password) {
        ResponseEntity<Map> response = registerRaw(email, password, "Test User");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    protected ResponseEntity<TokenResponse> loginRaw(String email, String password) {
        return rest.postForEntity("/api/auth/login",
                Map.of("email", email, "password", password), TokenResponse.class);
    }

    protected TokenResponse login(String email, String password) {
        ResponseEntity<TokenResponse> response = loginRaw(email, password);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody();
    }

    protected ResponseEntity<TokenResponse> refreshRaw(String refreshToken) {
        return rest.postForEntity("/api/auth/refresh",
                Map.of("refreshToken", refreshToken), TokenResponse.class);
    }

    protected ResponseEntity<Map> me(String accessToken) {
        return rest.exchange("/api/users/me", HttpMethod.GET, bearer(accessToken), Map.class);
    }

    protected ResponseEntity<Map> logout(String accessToken) {
        return rest.exchange("/api/auth/logout", HttpMethod.POST, bearer(accessToken), Map.class);
    }

    protected HttpEntity<Void> bearer(String accessToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(accessToken);
        return new HttpEntity<>(headers);
    }
}
