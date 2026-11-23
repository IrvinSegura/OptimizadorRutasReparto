package com.irvinsegura.routeplanner.identity.application;

import com.irvinsegura.routeplanner.identity.domain.port.PasswordResetTokenRepository;
import com.irvinsegura.routeplanner.identity.domain.port.RefreshTokenRepository;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RefreshTokenCleanupService {

    private static final Logger log = LoggerFactory.getLogger(RefreshTokenCleanupService.class);

    // Expired tokens are kept a little longer, so a stolen one replayed just after expiry is still recognized
    private static final Duration GRACE = Duration.ofDays(1);

    private final RefreshTokenRepository refreshTokens;
    private final PasswordResetTokenRepository resetTokens;
    private final Clock clock;

    RefreshTokenCleanupService(RefreshTokenRepository refreshTokens, PasswordResetTokenRepository resetTokens,
            Clock clock) {
        this.refreshTokens = refreshTokens;
        this.resetTokens = resetTokens;
        this.clock = clock;
    }

    @Transactional
    public int deleteExpired() {
        int deleted = refreshTokens.deleteExpiredBefore(clock.instant().minus(GRACE));
        log.info("Deleted {} expired refresh tokens", deleted);
        int links = resetTokens.deleteExpiredBefore(clock.instant());
        log.info("Deleted {} expired password reset links", links);
        return deleted;
    }
}
