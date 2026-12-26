package com.bugmemory.security;

import com.bugmemory.config.BugMemoryProperties;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Resolves users from {@code app_user} in PostgreSQL and provides a bootstrap
 * env-configured admin user when no database user record exists yet.
 */
@Service
public class AppUserDetailsService implements UserDetailsService {

    private static final Logger log = LoggerFactory.getLogger(AppUserDetailsService.class);

    private final Optional<AppUserRepository> appUserRepository;
    private final String bootstrapAdminUsername;
    private final String bootstrapAdminHash;

    public AppUserDetailsService(
            ObjectProvider<AppUserRepository> appUserRepositoryProvider,
            BugMemoryProperties properties,
            PasswordEncoder passwordEncoder
    ) {
        this.appUserRepository = Optional.ofNullable(appUserRepositoryProvider.getIfAvailable());

        String configuredUser = properties.security().adminUsername();
        this.bootstrapAdminUsername = (configuredUser == null || configuredUser.isBlank())
                ? "admin"
                : configuredUser.trim();

        String rawPassword = properties.security().adminPassword();
        if (rawPassword == null || rawPassword.isBlank()) {
            byte[] randomBytes = new byte[18];
            new SecureRandom().nextBytes(randomBytes);
            rawPassword = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
            log.warn("BUGMEMORY_ADMIN_PASSWORD not set. Generated bootstrap password for '{}': {}",
                    bootstrapAdminUsername, rawPassword);
        }
        this.bootstrapAdminHash = passwordEncoder.encode(rawPassword);
    }

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        if (appUserRepository.isPresent()) {
            try {
                var found = appUserRepository.get().findByUsername(username);
                if (found.isPresent()) {
                    var u = found.get();
                    return new AppUserDetails(
                            u.id(), u.tenantId(), u.username(), u.passwordHash(), u.role(), u.enabled());
                }
            } catch (DataAccessException ex) {
                log.debug("app_user lookup unavailable, falling back to bootstrap check: {}",
                        ex.getClass().getSimpleName());
            }
        }

        if (bootstrapAdminUsername.equals(username)) {
            return new AppUserDetails(0L, 1L, bootstrapAdminUsername, bootstrapAdminHash, "ADMIN", true);
        }

        throw new UsernameNotFoundException("User not found");
    }
}
