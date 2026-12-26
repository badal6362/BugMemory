package com.bugmemory.security;

import com.bugmemory.config.BugMemoryProperties;
import com.bugmemory.security.AppUserRepository.AppUserRecord;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;

/**
 * Handles self-service developer account registration with strict validation,
 * reserved username protection, least-privilege role enforcement ({@code USER}),
 * and zero-secret audit logging.
 */
@Service
public class UserRegistrationService {

    private static final Pattern VALID_USERNAME = Pattern.compile("^[A-Za-z0-9_.-]{3,32}$");
    private static final int MIN_PASSWORD_LENGTH = 8;
    private static final int MAX_PASSWORD_LENGTH = 128;
    private static final long DEFAULT_WORKSPACE_TENANT_ID = 1L;
    private static final String DEFAULT_ROLE = "USER";

    public record RegistrationResult(
            boolean success,
            HttpStatus status,
            AppUserRecord user,
            String errorMessage
    ) {
    }

    private final Optional<AppUserRepository> appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final String reservedAdminUsername;
    private final SecurityContextRepository securityContextRepository =
            new HttpSessionSecurityContextRepository();

    public UserRegistrationService(
            ObjectProvider<AppUserRepository> appUserRepositoryProvider,
            PasswordEncoder passwordEncoder,
            AuditLogService auditLogService,
            BugMemoryProperties properties
    ) {
        this.appUserRepository = Optional.ofNullable(appUserRepositoryProvider.getIfAvailable());
        this.passwordEncoder = passwordEncoder;
        this.auditLogService = auditLogService;
        String adminUser = properties.security().adminUsername();
        this.reservedAdminUsername = (adminUser == null || adminUser.isBlank()) ? "admin" : adminUser.trim();
    }

    public RegistrationResult registerUser(
            String rawUsername,
            String rawPassword,
            HttpServletRequest request,
            HttpServletResponse response
    ) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        String password = rawPassword == null ? "" : rawPassword;

        if (!VALID_USERNAME.matcher(username).matches()) {
            return new RegistrationResult(
                    false,
                    HttpStatus.BAD_REQUEST,
                    null,
                    "Username must be 3-32 characters using letters, numbers, '.', '-', or '_'."
            );
        }
        if (password.length() < MIN_PASSWORD_LENGTH || password.length() > MAX_PASSWORD_LENGTH) {
            return new RegistrationResult(
                    false,
                    HttpStatus.BAD_REQUEST,
                    null,
                    "Password must be between 8 and 128 characters."
            );
        }
        if (reservedAdminUsername.equalsIgnoreCase(username)) {
            auditLogService.record(DEFAULT_WORKSPACE_TENANT_ID, username, "AUTH_REGISTER", "USER", username, "CONFLICT", "");
            return new RegistrationResult(
                    false,
                    HttpStatus.CONFLICT,
                    null,
                    "That username is reserved or already registered."
            );
        }
        if (appUserRepository.isEmpty()) {
            return new RegistrationResult(
                    false,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    null,
                    "User registration store is currently unavailable."
            );
        }

        if (appUserRepository.get().findByUsername(username).isPresent()) {
            auditLogService.record(DEFAULT_WORKSPACE_TENANT_ID, username, "AUTH_REGISTER", "USER", username, "CONFLICT", "");
            return new RegistrationResult(
                    false,
                    HttpStatus.CONFLICT,
                    null,
                    "An account with that username already exists."
            );
        }

        String encoded = passwordEncoder.encode(password);
        Optional<AppUserRecord> createdOpt = appUserRepository.get()
                .createUser(DEFAULT_WORKSPACE_TENANT_ID, username, encoded, DEFAULT_ROLE);

        if (createdOpt.isEmpty()) {
            auditLogService.record(DEFAULT_WORKSPACE_TENANT_ID, username, "AUTH_REGISTER", "USER", username, "CONFLICT", "");
            return new RegistrationResult(
                    false,
                    HttpStatus.CONFLICT,
                    null,
                    "An account with that username already exists."
            );
        }

        AppUserRecord created = createdOpt.get();
        AppUserDetails details = new AppUserDetails(
                created.id(),
                created.tenantId(),
                created.username(),
                created.passwordHash(),
                created.role(),
                created.enabled()
        );
        Authentication auth = new UsernamePasswordAuthenticationToken(
                details, null, details.getAuthorities()
        );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, request, response);

        auditLogService.record(created.tenantId(), created.username(), "AUTH_REGISTER", "USER", created.username(), "CREATED", "");
        return new RegistrationResult(true, HttpStatus.CREATED, created, null);
    }
}
