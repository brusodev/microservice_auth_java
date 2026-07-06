package com.miraluh.authservice.auth;

import com.miraluh.authservice.auth.dto.ForgotPasswordRequest;
import com.miraluh.authservice.auth.dto.LoginRequest;
import com.miraluh.authservice.auth.dto.MessageResponse;
import com.miraluh.authservice.auth.dto.RefreshRequest;
import com.miraluh.authservice.auth.dto.RegisterRequest;
import com.miraluh.authservice.auth.dto.ResetPasswordRequest;
import com.miraluh.authservice.auth.dto.TokenResponse;
import com.miraluh.authservice.user.User;
import com.miraluh.authservice.user.dto.UserResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Authentication")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    @Operation(summary = "Register a new user and send a verification email")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody RegisterRequest request) {
        User user = authService.register(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(UserResponse.from(user));
    }

    @PostMapping("/login")
    @Operation(summary = "Authenticate and receive an access/refresh token pair")
    public TokenResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Rotate the refresh token and receive a new token pair")
    public TokenResponse refresh(@Valid @RequestBody RefreshRequest request) {
        return authService.refresh(request.refreshToken());
    }

    @PostMapping("/logout")
    @Operation(summary = "Blacklist the current access token and revoke refresh tokens")
    @SecurityRequirement(name = "bearerAuth")
    public MessageResponse logout(Authentication authentication) {
        Jwt jwt = (Jwt) authentication.getCredentials();
        authService.logout(jwt);
        return new MessageResponse("Logged out");
    }

    @GetMapping("/verify-email")
    @Operation(summary = "Verify the account email using the token sent by mail")
    public MessageResponse verifyEmail(@RequestParam("token") String token) {
        authService.verifyEmail(token);
        return new MessageResponse("Email verified");
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "Request a password reset link by email")
    public MessageResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        authService.forgotPassword(request.email());
        return new MessageResponse("If the email exists, a reset link has been sent");
    }

    @PostMapping("/reset-password")
    @Operation(summary = "Reset the password using the token sent by mail")
    public MessageResponse resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        authService.resetPassword(request.token(), request.newPassword());
        return new MessageResponse("Password updated");
    }
}
