package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.identity.PasswordResetMailer;
import com.irvinsegura.routeplanner.identity.domain.model.Email;
import com.irvinsegura.routeplanner.identity.domain.model.InvalidEmailException;
import com.irvinsegura.routeplanner.identity.domain.model.InvalidPasswordResetException;
import com.irvinsegura.routeplanner.identity.domain.model.PasswordPolicy;
import com.irvinsegura.routeplanner.identity.domain.model.User;
import com.irvinsegura.routeplanner.identity.domain.port.PasswordHasher;
import com.irvinsegura.routeplanner.identity.domain.port.PasswordResetTokenRepository;
import com.irvinsegura.routeplanner.identity.domain.port.PasswordResetTokenRepository.StoredResetToken;
import com.irvinsegura.routeplanner.identity.domain.port.RefreshTokenRepository;
import com.irvinsegura.routeplanner.identity.domain.port.UserRepository;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.shared.domain.SecretTokens;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Lets whoever forgot their password choose a new one through a link sent to their email. Asking for a link answers
 * the same whether the email has an account or not, so nobody learns who uses the platform.
 */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    /** Asking again sooner sends nothing, so the form cannot be used to flood someone's inbox. */
    static final Duration RESEND_INTERVAL = Duration.ofMinutes(1);

    private final PasswordResetTokenRepository tokens;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordHasher passwordHasher;
    private final ObjectProvider<PasswordResetMailer> mailer;
    private final Clock clock;
    private final Duration validity;
    private final String linkBase;

    PasswordResetService(PasswordResetTokenRepository tokens, UserRepository users,
            RefreshTokenRepository refreshTokens, PasswordHasher passwordHasher,
            ObjectProvider<PasswordResetMailer> mailer, Clock clock,
            @Value("${routeplanner.identity.password-reset-ttl}") Duration validity,
            @Value("${routeplanner.identity.password-reset-url}") String linkBase) {
        this.tokens = tokens;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordHasher = passwordHasher;
        this.mailer = mailer;
        this.clock = clock;
        this.validity = validity;
        this.linkBase = linkBase;
    }

    /**
     * Sends a link to choose a new password if the email has an account; otherwise does nothing, with no sign of it.
     * The email leaves once the transaction commits.
     */
    @Transactional
    public void request(String rawEmail) {
        Optional<User> found;
        try {
            found = users.findByEmailForUpdate(Email.of(rawEmail));
        } catch (InvalidEmailException e) {
            return;
        }
        if (found.isEmpty()) {
            return;
        }
        User user = found.get();
        Instant now = clock.instant();
        if (tokens.lastCreatedAt(user.id()).filter(last -> last.plus(RESEND_INTERVAL).isAfter(now)).isPresent()) {
            return;
        }
        // Only the newest link works, so an old email found later is useless
        tokens.useAllOf(user.id(), now);
        String token = SecretTokens.generate();
        tokens.insert(Ids.newId(), user.id(), SecretTokens.hash(token), now.plus(validity), now);
        String link = linkBase + token;
        afterCommit(() -> send(user, link));
    }

    /**
     * The account a link belongs to, so the page can say whose password is changing.
     *
     * @return the account's email
     */
    @Transactional(readOnly = true)
    public String preview(String token) {
        StoredResetToken stored = tokens.findByHash(SecretTokens.hash(token))
                .filter(found -> found.usableAt(clock.instant()))
                .orElseThrow(InvalidPasswordResetException::new);
        return users.findById(stored.userId()).map(user -> user.email().value())
                .orElseThrow(InvalidPasswordResetException::new);
    }

    /**
     * Sets the new password. The link stops working, the account is unlocked, and every open login ends, in case
     * someone else had the old password.
     *
     * @return the account's email, to sign in with
     */
    @Transactional
    public String reset(String token, String newPassword) {
        Instant now = clock.instant();
        StoredResetToken stored = tokens.findByHashForUpdate(SecretTokens.hash(token))
                .filter(found -> found.usableAt(now))
                .orElseThrow(InvalidPasswordResetException::new);
        User user = users.findById(stored.userId()).orElseThrow(InvalidPasswordResetException::new);
        PasswordPolicy.check(newPassword, user.email());
        users.updatePassword(user.id(), passwordHasher.hash(newPassword));
        tokens.useAllOf(user.id(), now);
        refreshTokens.revokeAllOfUser(user.id(), now);
        log.info("Password of account {} reset through an email link", user.id());
        return user.email().value();
    }

    private void send(User user, String link) {
        PasswordResetMailer sender = mailer.getIfAvailable();
        if (sender == null) {
            log.warn("No mailer for password reset links; account {} gets nothing", user.id());
            return;
        }
        try {
            sender.sendResetLink(user.email().value(), user.displayName(), link, validity);
        } catch (RuntimeException e) {
            log.warn("Could not send the password reset link of account {}", user.id(), e);
        }
    }

    private static void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
