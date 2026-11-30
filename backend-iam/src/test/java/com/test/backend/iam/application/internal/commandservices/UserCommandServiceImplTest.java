package com.test.backend.iam.application.internal.commandservices;

import com.test.backend.iam.application.internal.outboundservices.email.EmailService;
import com.test.backend.iam.application.internal.outboundservices.hashing.HashingService;
import com.test.backend.iam.application.internal.outboundservices.tokens.TokenService;
import com.test.backend.iam.application.internal.security.AccountProtectionService;
import com.test.backend.iam.application.internal.security.SecurityEventPublisher;
import com.test.backend.iam.application.internal.security.SessionAuditService;
import com.test.backend.iam.application.internal.security.TwoFactorService;
import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.domain.model.commands.SignUpCommand;
import com.test.backend.iam.domain.model.entities.Role;
import com.test.backend.iam.domain.model.events.UserRegisteredEvent;
import com.test.backend.iam.domain.model.exceptions.UserAlreadyExistsException;
import com.test.backend.iam.domain.model.valueobjects.Roles;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.IamRoleRepository;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserCommandServiceImplTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private IamRoleRepository roleRepository;

    @Mock
    private HashingService hashingService;

    @Mock
    private TokenService tokenService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private EmailService emailService;

    @Mock
    private EntityManager entityManager;

    @Mock
    private TwoFactorService twoFactorService;

    @Mock
    private SessionAuditService sessionAuditService;

    @Mock
    private AccountProtectionService accountProtectionService;

    @Mock
    private SecurityEventPublisher securityEventPublisher;

    @InjectMocks
    private UserCommandServiceImpl service;

    @Test
    void handleSignUpCreatesUserWhenEmailDoesNotExist() {
        var command = new SignUpCommand("newuser@safelab.pe", "Password123!", "New User", List.of(Roles.ROLE_USER));
        when(userRepository.findByEmail("newuser@safelab.pe")).thenReturn(Optional.empty());
        when(roleRepository.findByName(Roles.ROLE_USER)).thenReturn(Optional.of(new Role(Roles.ROLE_USER)));
        when(hashingService.encode("Password123!")).thenReturn("encodedPassword");

        Optional<User> result = service.handle(command);

        assertTrue(result.isPresent());
        assertEquals("newuser@safelab.pe", result.get().getEmail());
        verify(userRepository).save(any(User.class));
        verify(emailService).sendVerificationEmail(eq("newuser@safelab.pe"), eq("New User"), anyString());
        verify(eventPublisher).publishEvent(any(UserRegisteredEvent.class));
    }

    @Test
    void handleSignUpThrowsWhenEmailExistsAndIsConfirmed() {
        var command = new SignUpCommand("existing@safelab.pe", "Password123!", "Existing User", List.of(Roles.ROLE_USER));
        var existing = new User("existing@safelab.pe", "pwd", "Existing User");
        existing.setConfirmed(true);
        when(userRepository.findByEmail("existing@safelab.pe")).thenReturn(Optional.of(existing));

        var ex = assertThrows(UserAlreadyExistsException.class, () -> service.handle(command));

        assertEquals("Attempt to register with an already existing username or email in database", ex.getMessage());
        verify(userRepository).findByEmail("existing@safelab.pe");
        verifyNoMoreInteractions(userRepository);
        verifyNoInteractions(emailService, hashingService);
    }

    @Test
    void handleSignUpResendsCodeAndThrowsUnconfirmedWhenEmailExistsUnconfirmed() {
        var command = new SignUpCommand("unconfirmed@safelab.pe", "Password123!", "Unconfirmed User", List.of(Roles.ROLE_USER));
        var existing = new User("unconfirmed@safelab.pe", "pwd", "Unconfirmed User");
        existing.setConfirmed(false);
        existing.setConfirmationCode("000000");
        when(userRepository.findByEmail("unconfirmed@safelab.pe")).thenReturn(Optional.of(existing));

        var ex = assertThrows(UserAlreadyExistsException.class, () -> service.handle(command));

        assertEquals("EMAIL_ALREADY_EXISTS_UNCONFIRMED", ex.getMessage());
        assertNotNull(existing.getConfirmationCode());
        assertTrue(existing.getConfirmationCode().matches("\\d{6}"));
        verify(userRepository).save(existing);
        verify(emailService).sendVerificationEmail("unconfirmed@safelab.pe", "Unconfirmed User", existing.getConfirmationCode());
        verifyNoInteractions(hashingService, eventPublisher);
    }
}
