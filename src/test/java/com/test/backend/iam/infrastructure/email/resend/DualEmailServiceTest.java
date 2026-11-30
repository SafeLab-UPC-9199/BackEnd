package com.test.backend.iam.infrastructure.email.resend;

import com.resend.services.emails.model.CreateEmailOptions;
import com.resend.services.emails.model.CreateEmailResponse;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class DualEmailServiceTest {

    @Test
    void usesSmtpWhenConfigured() {
        ResendClient resendClient = mock(ResendClient.class);
        JavaMailSender mailSender = mock(JavaMailSender.class);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(mailSender);

        var service = new ResendEmailServiceImpl(
                resendClient, provider, "noreply@safelab.io", "smtp.gmail.com", "user@gmail.com", "onboarding@resend.dev");
        service.sendVerificationEmail("dest@example.com", "User", "123456");

        verify(mailSender).send(any(MimeMessage.class));
        verifyNoInteractions(resendClient);
    }

    @Test
    void fallsBackToResendWithConfiguredFromEmail() throws Exception {
        ResendClient resendClient = mock(ResendClient.class);
        when(resendClient.send(any())).thenReturn(new CreateEmailResponse());
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        var service = new ResendEmailServiceImpl(
                resendClient, provider, "", "", "", "alerts@verified.example.com");
        service.sendVerificationEmail("dest@example.com", "User", "654321");

        var captor = ArgumentCaptor.forClass(CreateEmailOptions.class);
        verify(resendClient).send(captor.capture());
        assertEquals("alerts@verified.example.com", captor.getValue().getFrom());
        assertTrue(captor.getValue().getTo().contains("dest@example.com"));
    }

    @Test
    void propagatesVerificationDeliveryFailure() throws Exception {
        ResendClient resendClient = mock(ResendClient.class);
        when(resendClient.send(any())).thenThrow(new RuntimeException("provider down"));
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        var service = new ResendEmailServiceImpl(
                resendClient, provider, "", "", "", "onboarding@resend.dev");

        assertThrows(RuntimeException.class, () ->
                service.sendVerificationEmail("dest@example.com", "User", "111222"));
    }

    @Test
    void sendWelcomeEmailDeliversViaResendAndDoesNotThrowOnFailure() throws Exception {
        ResendClient resendClient = mock(ResendClient.class);
        when(resendClient.send(any()))
                .thenReturn(new CreateEmailResponse())
                .thenThrow(new RuntimeException("403 Forbidden"));
        @SuppressWarnings("unchecked")
        ObjectProvider<JavaMailSender> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);

        var service = new ResendEmailServiceImpl(
                resendClient, provider, "", "", "", "onboarding@resend.dev");

        assertDoesNotThrow(() -> service.sendWelcomeEmail("user@example.com", "Test User"));
        var captor = ArgumentCaptor.forClass(CreateEmailOptions.class);
        verify(resendClient).send(captor.capture());
        assertEquals("Welcome to SafeLab", captor.getValue().getSubject());
        assertTrue(captor.getValue().getTo().contains("user@example.com"));

        assertDoesNotThrow(() -> service.sendWelcomeEmail("nonowner@example.com", "Non Owner"));
        verify(resendClient, times(2)).send(any());
    }
}
