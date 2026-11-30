package com.test.backend.iam.infrastructure.authorization.sfs.pipeline;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.test.backend.iam.application.internal.security.SessionAuditService;
import com.test.backend.iam.infrastructure.authorization.sfs.model.UsernamePasswordAuthenticationTokenBuilder;
import com.test.backend.iam.infrastructure.tokens.jwt.BearerTokenService;
import com.test.backend.iam.infrastructure.tokens.jwt.services.TokenServiceImpl;
import com.test.backend.shared.interfaces.rest.resources.ApiErrorResource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;

public class BearerAuthorizationRequestFilter extends OncePerRequestFilter {

    private static final Logger logger = LoggerFactory.getLogger(BearerAuthorizationRequestFilter.class);
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .findAndRegisterModules()
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    private final BearerTokenService tokenService;
    private final UserDetailsService userDetailsService;
    private final SessionAuditService sessionAuditService;

    public BearerAuthorizationRequestFilter(BearerTokenService tokenService, UserDetailsService userDetailsService) {
        this(tokenService, userDetailsService, null);
    }

    public BearerAuthorizationRequestFilter(BearerTokenService tokenService,
                                            UserDetailsService userDetailsService,
                                            SessionAuditService sessionAuditService) {
        this.tokenService = tokenService;
        this.userDetailsService = userDetailsService;
        this.sessionAuditService = sessionAuditService;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        try {
            var token = tokenService.getBearerTokenFrom(request);
            if (token != null && tokenService.validateToken(token)) {
                String issuer = tokenService.getIssuerFromToken(token);
                if (issuer != null && !TokenServiceImpl.ISSUER.equals(issuer)) {
                    writeUnauthorized(request, response, "Invalid token issuer");
                    return;
                }
                String sessionId = tokenService.getSessionIdFromToken(token);
                if (sessionId != null && !sessionId.isBlank() && sessionAuditService != null
                        && !sessionAuditService.isSessionActive(sessionId)) {
                    writeUnauthorized(request, response, "Session expired or revoked");
                    return;
                }
                var email = tokenService.getEmailFromToken(token);
                var userDetails = userDetailsService.loadUserByUsername(email);
                var authentication = UsernamePasswordAuthenticationTokenBuilder.build(userDetails, request);
                SecurityContextHolder.getContext().setAuthentication(authentication);
                if (sessionId != null && !sessionId.isBlank()) {
                    request.setAttribute("sessionId", sessionId);
                }
            }
        } catch (Exception e) {
            logger.error("Cannot set user authentication: {}", e.getMessage());
        }
        filterChain.doFilter(request, response);
    }

    private void writeUnauthorized(HttpServletRequest request, HttpServletResponse response, String message) throws IOException {
        SecurityContextHolder.clearContext();
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        var error = new ApiErrorResource(
                HttpStatus.UNAUTHORIZED.value(),
                HttpStatus.UNAUTHORIZED.getReasonPhrase(),
                message,
                request.getRequestURI(),
                Instant.now()
        );
        response.getWriter().write(MAPPER.writeValueAsString(error));
    }
}
