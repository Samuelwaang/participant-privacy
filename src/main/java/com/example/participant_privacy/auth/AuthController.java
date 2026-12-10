package com.example.participant_privacy.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("source-demo")
@RequestMapping("/api/auth")
public class AuthController {
    private final AccountService accounts;
    public AuthController(AccountService accounts) { this.accounts = accounts; }

    @GetMapping("/csrf")
    public TokenResponse csrf(CsrfToken token) { return new TokenResponse(token.getHeaderName(), token.getToken()); }

    @GetMapping("/me")
    public AccountResponse me(@AuthenticationPrincipal AccountPrincipal principal) {
        UserAccount account = accounts.current(principal);
        return new AccountResponse(account.getUsername(), account.isMustChangePassword(), account.getRole().name());
    }

    @PostMapping("/password")
    public void password(@AuthenticationPrincipal AccountPrincipal principal, @RequestBody PasswordRequest body,
            Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
        accounts.changePassword(principal, body.currentPassword(), body.newPassword());
        // A successful change invalidates this session; all other sessions fail the version check.
        new SecurityContextLogoutHandler().logout(request, response, authentication);
        response.setStatus(204);
    }

    public record TokenResponse(String headerName, String token) {}
    public record AccountResponse(String username, boolean mustChangePassword, String role) {}
    public record PasswordRequest(String currentPassword, String newPassword) {}
}
