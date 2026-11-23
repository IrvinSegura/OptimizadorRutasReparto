package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.identity.domain.model.Email;
import com.irvinsegura.routeplanner.identity.domain.model.PasswordPolicy;
import com.irvinsegura.routeplanner.identity.domain.model.User;
import com.irvinsegura.routeplanner.identity.domain.port.PasswordHasher;
import com.irvinsegura.routeplanner.identity.domain.port.UserRepository;
import com.irvinsegura.routeplanner.shared.domain.Ids;
import com.irvinsegura.routeplanner.organizations.Membership;
import com.irvinsegura.routeplanner.organizations.Organizations;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Sign-up creates the operator and their organization together, and signs them in. It needs the terms of service
 * accepted, and keeps that acceptance.
 */
@Service
public class RegistrationService {

    private final UserRepository users;
    private final PasswordHasher passwordHasher;
    private final Organizations organizations;
    private final SessionIssuer sessions;
    private final TermsService terms;
    private final Clock clock;

    RegistrationService(UserRepository users, PasswordHasher passwordHasher, Organizations organizations,
            SessionIssuer sessions, TermsService terms, Clock clock) {
        this.users = users;
        this.passwordHasher = passwordHasher;
        this.organizations = organizations;
        this.sessions = sessions;
        this.terms = terms;
        this.clock = clock;
    }

    @Transactional
    public AuthSession register(RegisterCommand command) {
        terms.requireAccepted(command.acceptedTerms());
        Email email = Email.of(command.email());
        PasswordPolicy.check(command.password(), email);
        User user = User.register(Ids.newId(), email, command.displayName(),
                passwordHasher.hash(command.password()), clock.instant());
        users.insert(user);
        terms.recordAccepted(user.id());
        Membership membership = organizations.createWithOwner(command.organizationName(), command.timeZone(),
                user.id());
        return sessions.startFamily(user.id(), membership);
    }

    /**
     * @param timeZone      the organization's IANA time zone; empty means Mexico City
     * @param acceptedTerms whether the operator accepted the terms of service in force
     */
    public record RegisterCommand(String email, String password, String displayName, String organizationName,
            String timeZone, boolean acceptedTerms) {

        // Keeps the password out of logs if the command is ever printed
        @Override
        public String toString() {
            return "RegisterCommand[email=%s, displayName=%s, organizationName=%s, timeZone=%s]"
                    .formatted(email, displayName, organizationName, timeZone);
        }
    }
}
