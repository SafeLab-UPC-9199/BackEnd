package com.test.backend.iam.application.internal.commandservices;

import com.test.backend.iam.application.internal.outboundservices.email.EmailService;
import com.test.backend.iam.application.internal.outboundservices.hashing.HashingService;
import com.test.backend.iam.application.internal.outboundservices.tokens.TokenService;
import com.test.backend.iam.application.internal.security.AccountProtectionService;
import com.test.backend.iam.application.internal.security.SecurityAuditService;
import com.test.backend.iam.application.internal.security.SessionAuditService;
import com.test.backend.iam.application.internal.security.TwoFactorService;
import com.test.backend.iam.domain.model.aggregates.User;
import com.test.backend.iam.domain.model.commands.ConfirmAccountCommand;
import com.test.backend.iam.domain.model.commands.SignInCommand;
import com.test.backend.iam.domain.model.commands.SignUpCommand;
import com.test.backend.iam.domain.model.entities.Role;
import com.test.backend.iam.domain.model.entities.UserSession;
import com.test.backend.iam.domain.model.exceptions.UserAlreadyExistsException;
import com.test.backend.iam.domain.model.exceptions.UserNotConfirmedException;
import com.test.backend.iam.domain.model.valueobjects.AuthenticatedUser;
import com.test.backend.iam.domain.model.valueobjects.Roles;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.IamRoleRepository;
import com.test.backend.iam.infrastructure.persistence.jpa.repositories.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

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
    private SecurityAuditService securityAuditService;

    @InjectMocks
    private UserCommandServiceImpl service;

    @Test
    @DisplayName("handle(SignInCommand) should return AuthenticatedUser when credentials are valid and account is confirmed (AAA)")
    void handle_SignIn_ShouldReturnAuthenticatedUser_WhenValidCredentialsAndConfirmed() {
        var command = new SignInCommand("operator@safelab.pe", "Password123!");
        var user = mock(User.class);
        when(userRepository.findByEmail("operator@safelab.pe")).thenReturn(Optional.of(user));
        when(user.getPassword()).thenReturn("encodedPassword");
        when(hashingService.matches("Password123!", "encodedPassword")).thenReturn(true);
        when(user.isConfirmed()).thenReturn(true);
        when(user.getEmail()).thenReturn("operator@safelab.pe");
        when(user.getRoles()).thenReturn(Set.of(new Role(Roles.ROLE_USER)));
        var session = new UserSession("sess-1", 1L, "operator@safelab.pe", null, "unknown", "Unknown", "Unknown",
                Instant.now(), Instant.now().plusSeconds(3600));
        when(sessionAuditService.createSession(eq(user), isNull(), anyString(), isNull(), isNull())).thenReturn(session);
        when(tokenService.generateToken(eq("operator@safelab.pe"), anyList(), isNull(), eq("sess-1")))
                .thenReturn("jwt-token-123");

        Optional<AuthenticatedUser> result = service.handle(command);

        assertTrue(result.isPresent());
        assertEquals("jwt-token-123", result.get().token());
        assertSame(user, result.get().user());
        verify(tokenService).generateToken(eq("operator@safelab.pe"), anyList(), isNull(), eq("sess-1"));
        verify(securityAuditService).record(eq("security.login.succeeded"), eq("operator@safelab.pe"), isNull(), anyString(), anyString());
    }

    @Test
    @DisplayName("handle(SignInCommand) should return empty when user does not exist (AAA)")
    void handle_SignIn_ShouldReturnEmpty_WhenUserNotFound() {
        var command = new SignInCommand("unknown@safelab.pe", "Password123!");
        when(userRepository.findByEmail("unknown@safelab.pe")).thenReturn(Optional.empty());

        Optional<AuthenticatedUser> result = service.handle(command);

        assertTrue(result.isEmpty());
        verify(userRepository).findByEmail("unknown@safelab.pe");
        verifyNoInteractions(hashingService, tokenService);
    }

    @Test
    @DisplayName("handle(SignInCommand) should return empty when password does not match (AAA)")
    void handle_SignIn_ShouldReturnEmpty_WhenPasswordInvalid() {
        var command = new SignInCommand("operator@safelab.pe", "WrongPassword!");
        var user = mock(User.class);
        when(userRepository.findByEmail("operator@safelab.pe")).thenReturn(Optional.of(user));
        when(user.getPassword()).thenReturn("encodedPassword");
        when(hashingService.matches("WrongPassword!", "encodedPassword")).thenReturn(false);

        Optional<AuthenticatedUser> result = service.handle(command);

        assertTrue(result.isEmpty());
        verify(userRepository).findByEmail("operator@safelab.pe");
        verify(hashingService).matches("WrongPassword!", "encodedPassword");
        verifyNoInteractions(tokenService);
    }

    @Test
    @DisplayName("handle(SignInCommand) auto-confirms unconfirmed account when requireEmailVerification is false")
    void handle_SignIn_ShouldAutoConfirmAndSucceed_WhenUnconfirmedAndVerificationNotRequired() {
        var command = new SignInCommand("unconfirmed@safelab.pe", "Password123!");
        var user = new User("unconfirmed@safelab.pe", "encodedPassword", "Unconfirmed User");
        user.setConfirmed(false);
        user.addRoles(List.of(new Role(Roles.ROLE_USER)));
        when(userRepository.findByEmail("unconfirmed@safelab.pe")).thenReturn(Optional.of(user));
        when(hashingService.matches("Password123!", "encodedPassword")).thenReturn(true);
        var session = new UserSession("sess-2", 1L, "unconfirmed@safelab.pe", null, "unknown", "Unknown", "Unknown",
                Instant.now(), Instant.now().plusSeconds(3600));
        when(sessionAuditService.createSession(eq(user), isNull(), anyString(), isNull(), isNull())).thenReturn(session);
        when(tokenService.generateToken(eq("unconfirmed@safelab.pe"), anyList(), isNull(), eq("sess-2")))
                .thenReturn("jwt-token-456");

        Optional<AuthenticatedUser> result = service.handle(command);

        assertTrue(result.isPresent());
        assertTrue(user.isConfirmed());
        assertEquals("jwt-token-456", result.get().token());
        verify(userRepository).save(user);
        verify(tokenService).generateToken(eq("unconfirmed@safelab.pe"), anyList(), isNull(), eq("sess-2"));
    }

    @Test
    @DisplayName("handle(SignInCommand) throws UserNotConfirmedException when unconfirmed and requireEmailVerification is true")
    void handle_SignIn_ShouldThrowException_WhenAccountNotConfirmedAndVerificationRequired() {
        ReflectionTestUtils.setField(service, "requireEmailVerification", true);
        var command = new SignInCommand("unconfirmed@safelab.pe", "Password123!");
        var user = mock(User.class);
        when(userRepository.findByEmail("unconfirmed@safelab.pe")).thenReturn(Optional.of(user));
        when(user.getPassword()).thenReturn("encodedPassword");
        when(hashingService.matches("Password123!", "encodedPassword")).thenReturn(true);
        when(user.isConfirmed()).thenReturn(false);

        assertThrows(UserNotConfirmedException.class, () -> service.handle(command));
        verify(userRepository).findByEmail("unconfirmed@safelab.pe");
        verify(hashingService).matches("Password123!", "encodedPassword");
        verifyNoInteractions(tokenService);
    }

    @Test
    @DisplayName("handle(SignUpCommand) auto-confirms user and sends best-effort welcome email when requireEmailVerification is false")
    void handle_SignUp_ShouldAutoConfirmAndSendWelcomeEmail_WhenVerificationNotRequired() {
        var command = new SignUpCommand(
                "newuser@safelab.pe",
                "Password123!",
                "New User",
                List.of(Roles.ROLE_USER)
        );
        when(userRepository.findByEmail("newuser@safelab.pe")).thenReturn(Optional.empty());
        when(roleRepository.findByName(Roles.ROLE_USER)).thenReturn(Optional.of(new Role(Roles.ROLE_USER)));
        when(hashingService.encode("Password123!")).thenReturn("encodedPassword");

        Optional<User> result = service.handle(command);

        assertTrue(result.isPresent());
        assertTrue(result.get().isConfirmed());
        verify(userRepository).save(result.get());
        verify(emailService).sendWelcomeEmail("newuser@safelab.pe", "New User");
        verify(emailService, never()).sendVerificationEmail(anyString(), anyString(), anyString());
        verify(eventPublisher).publishEvent(any(com.test.backend.iam.domain.model.events.UserRegisteredEvent.class));
    }

    @Test
    @DisplayName("handle(SignUpCommand) succeeds even if welcome email throws when requireEmailVerification is false")
    void handle_SignUp_ShouldSucceed_WhenWelcomeEmailFailsInDirectMode() {
        var command = new SignUpCommand(
                "newuser@safelab.pe",
                "Password123!",
                "New User",
                List.of(Roles.ROLE_USER)
        );
        when(userRepository.findByEmail("newuser@safelab.pe")).thenReturn(Optional.empty());
        when(roleRepository.findByName(Roles.ROLE_USER)).thenReturn(Optional.of(new Role(Roles.ROLE_USER)));
        when(hashingService.encode("Password123!")).thenReturn("encodedPassword");
        doThrow(new RuntimeException("403 Forbidden")).when(emailService).sendWelcomeEmail(anyString(), anyString());

        Optional<User> result = service.handle(command);

        assertTrue(result.isPresent());
        assertTrue(result.get().isConfirmed());
        verify(userRepository).save(result.get());
        verify(eventPublisher).publishEvent(any(com.test.backend.iam.domain.model.events.UserRegisteredEvent.class));
    }

    @Test
    @DisplayName("handle(SignUpCommand) throws sign-in prompt when email exists and requireEmailVerification is false")
    void handle_SignUp_ShouldThrowSignInMessage_WhenEmailExistsInDirectMode() {
        var command = new SignUpCommand(
                "existing@safelab.pe",
                "Password123!",
                "Existing User",
                List.of(Roles.ROLE_USER)
        );
        var existing = new User("existing@safelab.pe", "pwd", "Existing User");
        when(userRepository.findByEmail("existing@safelab.pe")).thenReturn(Optional.of(existing));

        var ex = assertThrows(UserAlreadyExistsException.class, () -> service.handle(command));
        assertEquals("This email is already registered. Please sign in instead.", ex.getMessage());
        verifyNoMoreInteractions(userRepository);
        verifyNoInteractions(emailService, hashingService);
    }

    @Test
    @DisplayName("handle(SignUpCommand) creates unconfirmed user and sends 6-digit code when requireEmailVerification is true")
    void handle_SignUp_ShouldCreateUnconfirmedUserAndSendCode_WhenVerificationRequired() {
        ReflectionTestUtils.setField(service, "requireEmailVerification", true);
        var command = new SignUpCommand(
                "newuser@safelab.pe",
                "Password123!",
                "New User",
                List.of(Roles.ROLE_USER)
        );
        when(userRepository.findByEmail("newuser@safelab.pe")).thenReturn(Optional.empty());
        var role = new Role(Roles.ROLE_USER);
        when(roleRepository.findByName(Roles.ROLE_USER)).thenReturn(Optional.of(role));
        when(hashingService.encode("Password123!")).thenReturn("encodedPassword");

        Optional<User> result = service.handle(command);

        assertTrue(result.isPresent());
        assertFalse(result.get().isConfirmed());
        assertNotNull(result.get().getConfirmationCode());
        assertTrue(result.get().getConfirmationCode().matches("\\d{6}"));
        verify(userRepository).save(any(User.class));
        verify(emailService).sendVerificationEmail(eq("newuser@safelab.pe"), eq("New User"), anyString());
        verify(eventPublisher).publishEvent(any(com.test.backend.iam.domain.model.events.UserRegisteredEvent.class));
    }

    @Test
    @DisplayName("handle(SignUpCommand) throws UserAlreadyExistsException when email already exists and is confirmed in strict mode")
    void handle_SignUp_ShouldThrowException_WhenEmailAlreadyExistsAndConfirmedInStrictMode() {
        ReflectionTestUtils.setField(service, "requireEmailVerification", true);
        var command = new SignUpCommand(
                "existing@safelab.pe",
                "Password123!",
                "Existing User",
                List.of(Roles.ROLE_USER)
        );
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
    @DisplayName("handle(SignUpCommand) regenerates code and throws EMAIL_ALREADY_EXISTS_UNCONFIRMED in strict mode")
    void handle_SignUp_ShouldResendCodeAndThrow_WhenEmailExistsUnconfirmedInStrictMode() {
        ReflectionTestUtils.setField(service, "requireEmailVerification", true);
        var command = new SignUpCommand(
                "unconfirmed@safelab.pe",
                "Password123!",
                "Unconfirmed User",
                List.of(Roles.ROLE_USER)
        );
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

    @Test
    @DisplayName("handle(ConfirmAccountCommand) should return true when code matches (AAA)")
    void handle_ConfirmAccount_ShouldReturnTrue_WhenCodeMatches() {
        var command = new ConfirmAccountCommand("user@safelab.pe", "123456");
        var user = new User("user@safelab.pe", "pwd", "User Name");
        user.setConfirmed(false);
        user.setConfirmationCode("123456");
        when(userRepository.findByEmail("user@safelab.pe")).thenReturn(Optional.of(user));

        boolean result = service.handle(command);

        assertTrue(result);
        assertTrue(user.isConfirmed());
        assertNull(user.getConfirmationCode());
        verify(userRepository).save(user);
    }

    @Test
    @DisplayName("handle(ConfirmAccountCommand) should return false when code does not match (AAA)")
    void handle_ConfirmAccount_ShouldReturnFalse_WhenCodeDoesNotMatch() {
        var command = new ConfirmAccountCommand("user@safelab.pe", "999999");
        var user = new User("user@safelab.pe", "pwd", "User Name");
        user.setConfirmed(false);
        user.setConfirmationCode("123456");
        when(userRepository.findByEmail("user@safelab.pe")).thenReturn(Optional.of(user));

        boolean result = service.handle(command);

        assertFalse(result);
        assertFalse(user.isConfirmed());
        verify(userRepository, never()).save(any());
    }

    @Test
    @DisplayName("handle(ConfirmAccountCommand) should return false when code does not match even if confirmed")
    void handle_ConfirmAccount_ShouldReturnFalse_WhenAlreadyConfirmedAndWrongCode() {
        var command = new ConfirmAccountCommand("user@safelab.pe", "000000");
        var user = new User("user@safelab.pe", "pwd", "User Name");
        user.setConfirmed(true);
        user.setConfirmationCode(null);
        when(userRepository.findByEmail("user@safelab.pe")).thenReturn(Optional.of(user));

        boolean result = service.handle(command);

        assertFalse(result);
        verify(userRepository, never()).save(any());
    }
}
