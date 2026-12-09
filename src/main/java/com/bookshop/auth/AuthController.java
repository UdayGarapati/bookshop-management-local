package com.bookshop.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;

/**
 * Session-based login, signup, and profile endpoints backed by the credentials CSV.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public static final String SESSION_USER = "bookshop.username";
    public static final String SESSION_ROLE = "bookshop.role";
    public static final String SESSION_FULLNAME = "bookshop.fullName";

    private final CredentialStoreService credentialStore;

    public AuthController(CredentialStoreService credentialStore) {
        this.credentialStore = credentialStore;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, String> payload,
                                                     HttpServletRequest request) throws IOException {
        String username = payload.get("username");
        String password = payload.get("password");

        Optional<UserAccount> accountOpt = credentialStore.authenticate(username, password);
        if (accountOpt.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Invalid username or password"));
        }

        UserAccount account = accountOpt.get();
        storeSession(request, account);
        return ResponseEntity.ok(userBody(account));
    }

    @PostMapping("/signup")
    public ResponseEntity<Map<String, Object>> signup(@RequestBody Map<String, String> payload,
                                                      HttpServletRequest request) throws IOException {
        try {
            UserAccount created = credentialStore.register(
                payload.get("username"),
                payload.get("password"),
                payload.get("fullName"),
                payload.get("role")
            );
            storeSession(request, created);
            return ResponseEntity.status(HttpStatus.CREATED).body(userBody(created));
        } catch (CredentialStoreService.DuplicateUserException e) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> currentUser(HttpServletRequest request) throws IOException {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute(SESSION_USER) == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("authenticated", false));
        }
        String username = session.getAttribute(SESSION_USER).toString();
        Optional<UserAccount> accountOpt = credentialStore.findByUsername(username);
        if (accountOpt.isPresent()) {
            return ResponseEntity.ok(userBody(accountOpt.get()));
        }
        return ResponseEntity.ok(Map.of(
            "authenticated", true,
            "username", username,
            "role", session.getAttribute(SESSION_ROLE),
            "fullName", session.getAttribute(SESSION_FULLNAME),
            "email", "",
            "phone", "",
            "address", "",
            "city", "",
            "postalCode", ""
        ));
    }

    @PutMapping("/profile")
    public ResponseEntity<Map<String, Object>> updateProfile(@RequestBody Map<String, String> payload,
                                                             HttpServletRequest request) throws IOException {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute(SESSION_USER) == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        String username = session.getAttribute(SESSION_USER).toString();
        try {
            UserAccount updated = credentialStore.updateProfile(
                username,
                payload.get("fullName"),
                payload.get("email"),
                payload.get("phone"),
                payload.get("address"),
                payload.get("city"),
                payload.get("postalCode")
            );
            session.setAttribute(SESSION_FULLNAME, updated.fullName());
            return ResponseEntity.ok(userBody(updated));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/password")
    public ResponseEntity<Map<String, Object>> changePassword(@RequestBody Map<String, String> payload,
                                                              HttpServletRequest request) throws IOException {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute(SESSION_USER) == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        String username = session.getAttribute(SESSION_USER).toString();
        try {
            credentialStore.changePassword(
                username,
                payload.get("currentPassword"),
                payload.get("newPassword")
            );
            return ResponseEntity.ok(Map.of("message", "Password updated successfully"));
        } catch (CredentialStoreService.InvalidCredentialsException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", e.getMessage()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.ok(Map.of("authenticated", false));
    }

    private static void storeSession(HttpServletRequest request, UserAccount account) {
        HttpSession oldSession = request.getSession(false);
        if (oldSession != null) {
            oldSession.invalidate();
        }
        HttpSession session = request.getSession(true);
        session.setAttribute(SESSION_USER, account.username());
        session.setAttribute(SESSION_ROLE, account.role());
        session.setAttribute(SESSION_FULLNAME, account.fullName());
    }

    private static Map<String, Object> userBody(UserAccount account) {
        return Map.of(
            "authenticated", true,
            "username", account.username(),
            "role", account.role(),
            "fullName", account.fullName(),
            "email", account.email(),
            "phone", account.phone(),
            "address", account.address(),
            "city", account.city(),
            "postalCode", account.postalCode()
        );
    }
}
