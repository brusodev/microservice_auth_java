package com.miraluh.authservice;

import com.miraluh.authservice.auth.dto.TokenResponse;
import com.miraluh.authservice.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AuthFlowIntegrationTest extends BaseIntegrationTest {

    @Test
    void registerLoginAndAccessProtectedRoute() {
        register("flow@miraluh.dev", "senha1234");

        TokenResponse tokens = login("flow@miraluh.dev", "senha1234");
        assertThat(tokens.accessToken()).isNotBlank();
        assertThat(tokens.refreshToken()).isNotBlank();
        assertThat(tokens.tokenType()).isEqualTo("Bearer");

        ResponseEntity<Map> me = me(tokens.accessToken());
        assertThat(me.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(me.getBody().get("email")).isEqualTo("flow@miraluh.dev");
    }

    @Test
    void protectedRouteWithoutTokenReturns401() {
        ResponseEntity<Map> response = rest.getForEntity("/api/users/me", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void registerWithDuplicateEmailReturns409() {
        register("dup@miraluh.dev", "senha1234");
        ResponseEntity<Map> response = registerRaw("dup@miraluh.dev", "senha1234", "Dup");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void registerWithShortPasswordReturns400() {
        ResponseEntity<Map> response = registerRaw("weak@miraluh.dev", "1234567", "Weak");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void loginWithWrongPasswordReturns401() {
        register("wrongpw@miraluh.dev", "senha1234");
        ResponseEntity<TokenResponse> response = loginRaw("wrongpw@miraluh.dev", "senhaErrada");
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void refreshRotatesTokenAndOldOneStopsWorking() {
        register("rotate@miraluh.dev", "senha1234");
        TokenResponse first = login("rotate@miraluh.dev", "senha1234");

        ResponseEntity<TokenResponse> rotated = refreshRaw(first.refreshToken());
        assertThat(rotated.getStatusCode()).isEqualTo(HttpStatus.OK);
        TokenResponse second = rotated.getBody();
        assertThat(second.refreshToken()).isNotEqualTo(first.refreshToken());

        // The new access token must work.
        assertThat(me(second.accessToken()).getStatusCode()).isEqualTo(HttpStatus.OK);

        // The rotated (old) refresh token must be rejected.
        assertThat(refreshRaw(first.refreshToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void reusingRevokedRefreshTokenRevokesTheWholeChain() {
        register("reuse@miraluh.dev", "senha1234");
        TokenResponse first = login("reuse@miraluh.dev", "senha1234");

        TokenResponse second = refreshRaw(first.refreshToken()).getBody();

        // Reuse of the already-rotated token: attack detected, chain revoked.
        assertThat(refreshRaw(first.refreshToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // The legitimately issued token was also revoked as part of the chain.
        assertThat(refreshRaw(second.refreshToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void logoutBlacklistsAccessTokenAndRevokesRefresh() {
        register("logout@miraluh.dev", "senha1234");
        TokenResponse tokens = login("logout@miraluh.dev", "senha1234");

        assertThat(me(tokens.accessToken()).getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(logout(tokens.accessToken()).getStatusCode()).isEqualTo(HttpStatus.OK);

        // Same access token is now blacklisted in Redis.
        assertThat(me(tokens.accessToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);

        // Refresh token was revoked too.
        assertThat(refreshRaw(tokens.refreshToken()).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void verifyEmailMarksUserAsVerified() {
        register("verify@miraluh.dev", "senha1234");
        User user = userRepository.findByEmail("verify@miraluh.dev").orElseThrow();
        assertThat(user.isEmailVerified()).isFalse();
        assertThat(user.getVerificationToken()).isNotBlank();

        ResponseEntity<Map> response = rest.getForEntity(
                "/api/auth/verify-email?token=" + user.getVerificationToken(), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);

        User verified = userRepository.findByEmail("verify@miraluh.dev").orElseThrow();
        assertThat(verified.isEmailVerified()).isTrue();
        assertThat(verified.getVerificationToken()).isNull();
    }

    @Test
    void verifyEmailWithUnknownTokenReturns401() {
        ResponseEntity<Map> response = rest.getForEntity(
                "/api/auth/verify-email?token=does-not-exist", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void forgotAndResetPasswordFlow() {
        register("reset@miraluh.dev", "senhaAntiga1");

        ResponseEntity<Map> forgot = rest.postForEntity("/api/auth/forgot-password",
                Map.of("email", "reset@miraluh.dev"), Map.class);
        assertThat(forgot.getStatusCode()).isEqualTo(HttpStatus.OK);

        String resetToken = userRepository.findByEmail("reset@miraluh.dev").orElseThrow().getResetToken();
        assertThat(resetToken).isNotBlank();

        ResponseEntity<Map> reset = rest.postForEntity("/api/auth/reset-password",
                Map.of("token", resetToken, "newPassword", "senhaNova22"), Map.class);
        assertThat(reset.getStatusCode()).isEqualTo(HttpStatus.OK);

        assertThat(loginRaw("reset@miraluh.dev", "senhaAntiga1").getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(loginRaw("reset@miraluh.dev", "senhaNova22").getStatusCode())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void forgotPasswordForUnknownEmailStillReturns200() {
        ResponseEntity<Map> response = rest.postForEntity("/api/auth/forgot-password",
                Map.of("email", "ghost@miraluh.dev"), Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void healthEndpointIsPublic() {
        ResponseEntity<Map> response = rest.getForEntity("/actuator/health", Map.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("status")).isEqualTo("UP");
    }

    @Test
    void swaggerUiIsPublic() {
        ResponseEntity<String> response = rest.getForEntity("/swagger-ui/index.html", String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    }
}
