package com.example.participant_privacy.admin;

import com.example.participant_privacy.auth.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@Profile("source-demo")
@RequestMapping("/api/admin/accounts")
public class ParticipantAccountController {
    private final AccountService accounts;
    public ParticipantAccountController(AccountService accounts) { this.accounts=accounts; }
    @GetMapping
    public AccountService.AccountPage list(@AuthenticationPrincipal AccountPrincipal principal,
            @RequestParam(defaultValue="") String search,@RequestParam(defaultValue="0") int page) {
        return accounts.listParticipants(principal,search,page);
    }
    @PostMapping
    public ResponseEntity<AccountService.IssuedPassword> create(@AuthenticationPrincipal AccountPrincipal principal,@RequestBody CreateRequest body) {
        return ResponseEntity.status(201).cacheControl(org.springframework.http.CacheControl.noStore())
                .body(accounts.issueParticipant(principal,body.username(),body.participantId()));
    }
    @PostMapping("/{id}/reset-password")
    public ResponseEntity<AccountService.IssuedPassword> reset(@AuthenticationPrincipal AccountPrincipal principal,@PathVariable Long id,@RequestBody VersionRequest body) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                .body(accounts.resetParticipant(principal,id,body.version()));
    }
    @PostMapping("/{id}/access")
    public AccountService.AccountView access(@AuthenticationPrincipal AccountPrincipal principal,@PathVariable Long id,@RequestBody AccessRequest body) {
        return accounts.updateParticipantAccess(principal,id,body.version(),body.action());
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String,String>> invalid(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("message",ex.getMessage()));
    }
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String,String>> conflict(IllegalStateException ex) {
        return ResponseEntity.status(409).body(Map.of("message",ex.getMessage()));
    }
    @ExceptionHandler({org.springframework.dao.DataIntegrityViolationException.class,org.springframework.dao.OptimisticLockingFailureException.class})
    public ResponseEntity<Map<String,String>> concurrent() {
        return ResponseEntity.status(409).body(Map.of("message","An account already exists or was changed by another operation. Refresh before retrying."));
    }
    public record CreateRequest(String username,String participantId) {}
    public record VersionRequest(Long version) {}
    public record AccessRequest(Long version,String action) {}
}
