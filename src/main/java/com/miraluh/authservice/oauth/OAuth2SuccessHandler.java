package com.miraluh.authservice.oauth;

import com.miraluh.authservice.auth.AuthService;
import com.miraluh.authservice.auth.dto.TokenResponse;
import com.miraluh.authservice.user.User;
import com.miraluh.authservice.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.SimpleUrlAuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.io.IOException;

@Component
public class OAuth2SuccessHandler extends SimpleUrlAuthenticationSuccessHandler {

    private final UserRepository userRepository;
    private final AuthService authService;
    private final String redirectUri;

    public OAuth2SuccessHandler(
            UserRepository userRepository,
            AuthService authService,
            @Value("${app.oauth2.redirect-uri}") String redirectUri
    ) {
        this.userRepository = userRepository;
        this.authService = authService;
        this.redirectUri = redirectUri;
        setAlwaysUseDefaultTargetUrl(true);
    }

    @Override
    @Transactional
    public void onAuthenticationSuccess(
            HttpServletRequest request,
            HttpServletResponse response,
            Authentication authentication
    ) throws IOException {
        OAuth2User oauthUser = (OAuth2User) authentication.getPrincipal();
        String email = oauthUser.getAttribute("email");
        String name = oauthUser.getAttribute("name");

        User user = userRepository.findByEmail(email.toLowerCase()).orElseGet(() -> {
            User created = new User();
            created.setEmail(email.toLowerCase());
            created.setName(name != null ? name : email);
            created.setProvider("GOOGLE");
            return created;
        });
        user.setEmailVerified(true);
        user = userRepository.save(user);

        TokenResponse tokens = authService.issueTokenPair(user);

        String targetUrl = UriComponentsBuilder.fromUriString(redirectUri)
                .queryParam("accessToken", tokens.accessToken())
                .queryParam("refreshToken", tokens.refreshToken())
                .build().toUriString();
        getRedirectStrategy().sendRedirect(request, response, targetUrl);
    }
}
