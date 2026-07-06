package com.miraluh.authservice.token;

import com.miraluh.authservice.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "test-secret-key-0123456789abcdef0123456789";

    private JwtService jwtService;
    private User user;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(SECRET, Duration.ofMinutes(15));
        user = new User();
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        user.setEmail("bruno@miraluh.dev");
        user.setName("Bruno");
        user.setRoles("USER,ADMIN");
    }

    @Test
    void generatesTokenWithExpectedClaims() {
        String token = jwtService.generateAccessToken(user);

        Jwt jwt = jwtService.decode(token);

        assertThat(jwt.getSubject()).isEqualTo(user.getId().toString());
        assertThat(jwt.getClaimAsString("email")).isEqualTo("bruno@miraluh.dev");
        assertThat(jwt.getClaimAsStringList("roles")).isEqualTo(List.of("USER", "ADMIN"));
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getExpiresAt()).isAfter(jwt.getIssuedAt());
    }

    @Test
    void rejectsTokenSignedWithAnotherKey() {
        JwtService other = new JwtService("another-secret-key-0123456789abcdef012345", Duration.ofMinutes(15));
        String token = other.generateAccessToken(user);

        assertThatThrownBy(() -> jwtService.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsExpiredToken() {
        // Issue the token 20 minutes in the past: with a 15 min TTL it is expired
        // by more than the decoder's default 60s clock skew.
        JwtService expiring = new JwtService(SECRET, Duration.ofMinutes(15));
        expiring.setClock(Clock.offset(Clock.systemUTC(), Duration.ofMinutes(-20)));
        String token = expiring.generateAccessToken(user);

        assertThatThrownBy(() -> jwtService.decode(token))
                .isInstanceOf(JwtException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void rejectsMalformedToken() {
        assertThatThrownBy(() -> jwtService.decode("not-a-jwt")).isInstanceOf(JwtException.class);
    }

    @Test
    void rejectsSecretShorterThan32Bytes() {
        assertThatThrownBy(() -> new JwtService("short-secret", Duration.ofMinutes(15)))
                .isInstanceOf(IllegalStateException.class);
    }
}
