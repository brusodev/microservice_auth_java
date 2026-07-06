package com.miraluh.authservice.auth;

import com.miraluh.authservice.auth.dto.LoginRequest;
import com.miraluh.authservice.auth.dto.RegisterRequest;
import com.miraluh.authservice.auth.dto.TokenResponse;
import com.miraluh.authservice.exception.EmailAlreadyUsedException;
import com.miraluh.authservice.exception.InvalidTokenException;
import com.miraluh.authservice.mail.MailService;
import com.miraluh.authservice.token.JwtService;
import com.miraluh.authservice.token.RefreshToken;
import com.miraluh.authservice.token.RefreshTokenRepository;
import com.miraluh.authservice.token.TokenBlacklistService;
import com.miraluh.authservice.user.User;
import com.miraluh.authservice.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;
    @Mock
    private JwtService jwtService;
    @Mock
    private TokenBlacklistService blacklistService;
    @Mock
    private MailService mailService;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, refreshTokenRepository, passwordEncoder,
                jwtService, blacklistService, mailService, Duration.ofDays(7));
    }

    private User userWithPassword(String rawPassword) {
        User user = new User();
        ReflectionTestUtils.setField(user, "id", UUID.randomUUID());
        user.setEmail("bruno@miraluh.dev");
        user.setName("Bruno");
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        return user;
    }

    @Test
    void registerRejectsDuplicateEmail() {
        when(userRepository.existsByEmail("bruno@miraluh.dev")).thenReturn(true);

        assertThatThrownBy(() -> authService.register(
                new RegisterRequest("Bruno@miraluh.dev", "senha1234", "Bruno")))
                .isInstanceOf(EmailAlreadyUsedException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void registerHashesPasswordAndSendsVerificationEmail() {
        when(userRepository.existsByEmail("bruno@miraluh.dev")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        User saved = authService.register(new RegisterRequest("Bruno@miraluh.dev", "senha1234", "Bruno"));

        assertThat(saved.getPasswordHash()).isNotEqualTo("senha1234");
        assertThat(passwordEncoder.matches("senha1234", saved.getPasswordHash())).isTrue();
        assertThat(saved.getVerificationToken()).isNotBlank();
        verify(mailService).sendVerificationEmail(eq("bruno@miraluh.dev"), anyString());
    }

    @Test
    void loginWithWrongPasswordThrowsBadCredentials() {
        when(userRepository.findByEmail("bruno@miraluh.dev"))
                .thenReturn(Optional.of(userWithPassword("senha1234")));

        assertThatThrownBy(() -> authService.login(new LoginRequest("bruno@miraluh.dev", "errada9999")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void loginWithUnknownEmailThrowsBadCredentials() {
        when(userRepository.findByEmail("ghost@miraluh.dev")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(new LoginRequest("ghost@miraluh.dev", "senha1234")))
                .isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void loginIssuesAccessAndRefreshTokens() {
        User user = userWithPassword("senha1234");
        when(userRepository.findByEmail("bruno@miraluh.dev")).thenReturn(Optional.of(user));
        when(jwtService.generateAccessToken(user)).thenReturn("access-token");
        when(jwtService.getAccessTtl()).thenReturn(Duration.ofMinutes(15));

        TokenResponse response = authService.login(new LoginRequest("bruno@miraluh.dev", "senha1234"));

        assertThat(response.accessToken()).isEqualTo("access-token");
        assertThat(response.refreshToken()).isNotBlank();
        assertThat(response.expiresIn()).isEqualTo(900);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(captor.capture());
        assertThat(captor.getValue().getTokenHash())
                .isEqualTo(AuthService.sha256(response.refreshToken()));
    }

    @Test
    void refreshWithRevokedTokenRevokesWholeChain() {
        User user = userWithPassword("senha1234");
        RefreshToken revoked = new RefreshToken();
        revoked.setUser(user);
        revoked.setRevoked(true);
        revoked.setExpiresAt(Instant.now().plus(Duration.ofDays(1)));
        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> authService.refresh("stolen-token"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("reuse");
        verify(refreshTokenRepository).revokeAllByUserId(user.getId());
    }

    @Test
    void refreshWithExpiredTokenIsRejected() {
        User user = userWithPassword("senha1234");
        RefreshToken expired = new RefreshToken();
        expired.setUser(user);
        expired.setExpiresAt(Instant.now().minusSeconds(60));
        when(refreshTokenRepository.findByTokenHash(anyString())).thenReturn(Optional.of(expired));

        assertThatThrownBy(() -> authService.refresh("old-token"))
                .isInstanceOf(InvalidTokenException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void refreshRotatesValidToken() {
        User user = userWithPassword("senha1234");
        RefreshToken valid = new RefreshToken();
        valid.setUser(user);
        valid.setExpiresAt(Instant.now().plus(Duration.ofDays(1)));
        when(refreshTokenRepository.findByTokenHash(AuthService.sha256("valid-token")))
                .thenReturn(Optional.of(valid));
        when(jwtService.generateAccessToken(user)).thenReturn("new-access");
        when(jwtService.getAccessTtl()).thenReturn(Duration.ofMinutes(15));

        TokenResponse response = authService.refresh("valid-token");

        assertThat(valid.isRevoked()).isTrue();
        assertThat(response.accessToken()).isEqualTo("new-access");
        assertThat(response.refreshToken()).isNotEqualTo("valid-token");
    }
}
