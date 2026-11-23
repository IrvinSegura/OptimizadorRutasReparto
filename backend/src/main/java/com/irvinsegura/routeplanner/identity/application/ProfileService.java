package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.identity.domain.model.InvalidCredentialsException;
import com.irvinsegura.routeplanner.identity.domain.port.UserRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProfileService {

    private final UserRepository users;
    private final TermsService terms;

    ProfileService(UserRepository users, TermsService terms) {
        this.users = users;
        this.terms = terms;
    }

    @Transactional(readOnly = true)
    public OperatorProfile profile(UUID userId) {
        // A valid token for a deleted account is treated like any other invalid credential
        return users.findById(userId)
                .map(user -> new OperatorProfile(user.id(), user.email().value(), user.displayName(),
                        terms.version(), terms.acceptedCurrent(user.id())))
                .orElseThrow(InvalidCredentialsException::new);
    }

    /**
     * @param termsVersion  the terms of service in force
     * @param termsAccepted whether the operator accepted them; the panel asks until they do
     */
    public record OperatorProfile(UUID id, String email, String displayName, String termsVersion,
            boolean termsAccepted) {
    }
}
