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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Duration VERIFICATION_TOKEN_TTL = Duration.ofHours(24);
    private static final Duration RESET_TOKEN_TTL = Duration.ofMinutes(30);

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TokenBlacklistService blacklistService;
    private final MailService mailService;
    private final Duration refreshTtl;

    public AuthService(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService,
            TokenBlacklistService blacklistService,
            MailService mailService,
            @Value("${app.jwt.refresh-ttl}") Duration refreshTtl
    ) {
        this.userRepository = userRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.blacklistService = blacklistService;
        this.mailService = mailService;
        this.refreshTtl = refreshTtl;
    }

    @Transactional
    public User register(RegisterRequest request) {
        String email = request.email().toLowerCase();
        if (userRepository.existsByEmail(email)) {
            throw new EmailAlreadyUsedException();
        }
        User user = new User();
        user.setEmail(email);
        user.setName(request.name());
        user.setPasswordHash(passwordEncoder.encode(request.password()));
        user.setVerificationToken(UUID.randomUUID().toString());
        user.setVerificationTokenExpiresAt(Instant.now().plus(VERIFICATION_TOKEN_TTL));
        user = userRepository.save(user);
        mailService.sendVerificationEmail(user.getEmail(), user.getVerificationToken());
        return user;
    }

    @Transactional
    public TokenResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.email().toLowerCase())
                .orElseThrow(() -> new BadCredentialsException("Invalid credentials"));
        if (user.getPasswordHash() == null
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new BadCredentialsException("Invalid credentials");
        }
        return issueTokenPair(user);
    }

    // noRollbackFor: on reuse detection the chain revocation must be committed,
    // even though the request itself fails with 401.
    @Transactional(noRollbackFor = InvalidTokenException.class)
    public TokenResponse refresh(String rawRefreshToken) {
        RefreshToken stored = refreshTokenRepository.findByTokenHash(sha256(rawRefreshToken))
                .orElseThrow(() -> new InvalidTokenException("Invalid refresh token"));

        if (stored.isRevoked()) {
            // Reuse of a rotated token: assume theft, revoke the whole chain for this user.
            int revoked = refreshTokenRepository.revokeAllByUserId(stored.getUser().getId());
            log.warn("Refresh token reuse detected for user {}. Revoked {} active tokens.",
                    stored.getUser().getId(), revoked);
            throw new InvalidTokenException("Refresh token reuse detected; all sessions revoked");
        }
        if (stored.isExpired()) {
            throw new InvalidTokenException("Refresh token expired");
        }

        stored.setRevoked(true);
        return issueTokenPair(stored.getUser());
    }

    @Transactional
    public void logout(Jwt accessToken) {
        Duration remaining = Duration.between(Instant.now(), accessToken.getExpiresAt());
        blacklistService.blacklist(accessToken.getId(), remaining);
        refreshTokenRepository.revokeAllByUserId(UUID.fromString(accessToken.getSubject()));
    }

    @Transactional
    public void verifyEmail(String token) {
        User user = userRepository.findByVerificationToken(token)
                .orElseThrow(() -> new InvalidTokenException("Invalid verification token"));
        if (user.getVerificationTokenExpiresAt() == null
                || Instant.now().isAfter(user.getVerificationTokenExpiresAt())) {
            throw new InvalidTokenException("Verification token expired");
        }
        user.setEmailVerified(true);
        user.setVerificationToken(null);
        user.setVerificationTokenExpiresAt(null);
    }

    @Transactional
    public void forgotPassword(String email) {
        userRepository.findByEmail(email.toLowerCase()).ifPresent(user -> {
            user.setResetToken(UUID.randomUUID().toString());
            user.setResetTokenExpiresAt(Instant.now().plus(RESET_TOKEN_TTL));
            mailService.sendPasswordResetEmail(user.getEmail(), user.getResetToken());
        });
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        User user = userRepository.findByResetToken(token)
                .orElseThrow(() -> new InvalidTokenException("Invalid reset token"));
        if (user.getResetTokenExpiresAt() == null
                || Instant.now().isAfter(user.getResetTokenExpiresAt())) {
            throw new InvalidTokenException("Reset token expired");
        }
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setResetToken(null);
        user.setResetTokenExpiresAt(null);
        refreshTokenRepository.revokeAllByUserId(user.getId());
    }

    @Transactional
    public TokenResponse issueTokenPair(User user) {
        String accessToken = jwtService.generateAccessToken(user);

        byte[] bytes = new byte[48];
        SECURE_RANDOM.nextBytes(bytes);
        String rawRefreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        RefreshToken refreshToken = new RefreshToken();
        refreshToken.setTokenHash(sha256(rawRefreshToken));
        refreshToken.setUser(user);
        refreshToken.setExpiresAt(Instant.now().plus(refreshTtl));
        refreshTokenRepository.save(refreshToken);

        return TokenResponse.of(accessToken, rawRefreshToken, jwtService.getAccessTtl().toSeconds());
    }

    static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
