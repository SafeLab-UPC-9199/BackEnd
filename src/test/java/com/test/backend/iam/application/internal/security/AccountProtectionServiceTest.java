package com.test.backend.iam.application.internal.security;

import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.domain.model.exceptions.AccountLockedException;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.UserRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccountProtectionServiceTest {

    @Test
    void locksUserAndEmailIpPairAfterFiveFailedAttemptsWithoutBlockingOtherUsersOnSameIp() {
        var userRepository = mock(UserRepository.class);
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        var service = new AccountProtectionService(userRepository);
        var user = new User("op@safelab.com", "pw", "Operator");
        var other = new User("other@safelab.com", "pw", "Other");

        for (int i = 0; i < 5; i++) {
            service.recordFailedAttempt(user, "op@safelab.com", "127.0.0.1");
        }

        assertEquals(5, user.getFailedAttempts());
        assertNotNull(user.getLockedUntil());
        assertThrows(AccountLockedException.class, () -> service.checkNotLocked(user, "op@safelab.com", "10.0.0.99"));
        assertThrows(AccountLockedException.class, () -> service.checkNotLocked(null, "op@safelab.com", "127.0.0.1"));
        assertDoesNotThrow(() -> service.checkNotLocked(other, "other@safelab.com", "127.0.0.1"));

        service.resetFailedAttempts(user, "op@safelab.com", "127.0.0.1");
        assertEquals(0, user.getFailedAttempts());
        assertNull(user.getLockedUntil());
        assertDoesNotThrow(() -> service.checkNotLocked(user, "op@safelab.com", "127.0.0.1"));
    }

    @Test
    void detectsExpiredPasswordAsAtRisk() {
        var service = new AccountProtectionService(mock(UserRepository.class));
        var user = new User("op@safelab.com", "pw", "Operator");

        assertFalse(service.isAtRisk(user));
        user.setPasswordUpdatedAt(Instant.now().minus(95, ChronoUnit.DAYS));
        assertTrue(service.isAtRisk(user));
    }
}
