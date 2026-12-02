# ADR-008: Seguridad, autenticacion 2FA, sesiones y auditoria centralizada (Iteracion 4 / QAS-05, QAS-06)

**Estado:** Aceptado  
**Fecha:** 2026-11-29  
**Decisores:** Equipo de desarrollo SafeLab  
**Revisa:** ADR-002 (outbox transversal), ADR-005 (RabbitMQ/DLQ), ADR-006 (edge gateway JWT)

## Contexto

Para cubrir los requisitos de seguridad de la Iteracion 4 (`QAS-05`, `QAS-06`, `US32`), SafeLab necesitaba reforzar el ciclo completo de identidad y auditoria sin romper el desacople entre microservicios ni el despliegue monolitico de respaldo:

1. **Autenticacion multifactor (2FA TOTP) y codigos de respaldo:** proteger cuentas frente a robo de credenciales.
2. **Proteccion contra fuerza bruta y caducidad de contrasena:** limitar intentos fallidos con bloqueo temporal y alertar al usuario cuando su contrasena supera la antiguedad maxima permitida.
3. **Gestion y revocacion de sesiones activas:** superar la limitacion de JWT sin estado descrita en ADR-006 mediante sesiones persistidas y verificables en el edge gateway.
4. **Rate limiting en borde e ingesta:** frenar trafico abusivo tanto en el API Gateway como en el endpoint publico de ingesta IoT (`/api/v1/telemetry/ingestion`).
5. **Auditoria centralizada e inmutable de eventos de seguridad:** registrar inicios de sesion exitosos/fallidos, errores 2FA y revocaciones en `safelab_compliance.audit_trails` de forma desacoplada y versionada.

## Decision

1. **2FA TOTP (RFC 6238) y codigos de respaldo en IAM**
   - `TwoFactorService` (`backend-iam/src/main/java/com/test/backend/iam/application/internal/security/TwoFactorService.java` y `src/main/java/com/test/backend/iam/application/internal/security/TwoFactorService.java`) genera secretos Base32 de 20 bytes, URIs `otpauth://totp/SafeLab:...`, verifica codigos TOTP HMAC-SHA1 de 6 digitos (ventana de -1 a +1 paso de 30 s con comparacion en tiempo constante `MessageDigest.isEqual`) y emite/consume 8 codigos de respaldo de un solo uso almacenados como hashes (`User.backupCodesHash`).
   - `SecurityController` (`backend-iam/src/main/java/com/test/backend/iam/interfaces/rest/SecurityController.java` y `src/main/java/com/test/backend/iam/interfaces/rest/SecurityController.java`) expone `/api/v1/security/status`, `/2fa/setup`, `/2fa/enable`, `/2fa/disable` y `/2fa/backup-codes`.
   - En el frontend, `SecurityAccessPageComponent` (`frontend/src/app/automation/presentation/pages/security-access-page/security-access-page.component.ts`) renderiza el QR de configuracion `otpauth://`, permite activar/desactivar 2FA, regenerar codigos de respaldo y consultar el estado de seguridad.

2. **Bloqueo por intentos fallidos, politicas de contrasena y correo transaccional**
   - `AccountProtectionService` (`backend-iam/src/main/java/com/test/backend/iam/application/internal/security/AccountProtectionService.java` y `src/main/java/com/test/backend/iam/application/internal/security/AccountProtectionService.java`) bloquea la cuenta e IP tras `MAX_FAILED_ATTEMPTS = 5` intentos fallidos durante `LOCK_DURATION = 15` minutos (`AccountLockedException`, HTTP `423 Locked` en `AuthenticationController`), y evalua la expiracion de contrasena con `security.password.max-age-days` (default `90` dias, estado `AT_RISK` / `SECURE`).
   - `ResendEmailServiceImpl` (`backend-iam/src/main/java/com/test/backend/iam/infrastructure/email/resend/ResendEmailServiceImpl.java` y `src/main/java/com/test/backend/iam/infrastructure/email/resend/ResendEmailServiceImpl.java`) envia correos asincronos de verificacion, bienvenida y alertas usando SMTP (`JavaMailSender` cuando `MAIL_HOST` y `MAIL_USERNAME` estan configurados) con respaldo mediante `ResendClient`.

3. **Sesiones auditables, revocacion remota y validacion en el Gateway**
   - `SessionAuditService` (`backend-iam/src/main/java/com/test/backend/iam/application/internal/security/SessionAuditService.java` y `src/main/java/com/test/backend/iam/application/internal/security/SessionAuditService.java`) persiste cada sesion en `safelab_iam.user_sessions` (`UserSession`) con IP, `User-Agent`, ubicacion y expiracion (`authorization.jwt.expiration.minutes=60`), y permite listarlas y revocarlas desde `SecurityController` (`GET /api/v1/security/sessions`, `DELETE /api/v1/security/sessions/{sessionId}`, `GET /api/v1/security/sessions/{sessionId}/active`).
   - `TokenServiceImpl` emite JWT HS256 con `iss=safelab-iam` e incluye `sessionId` (`jti` y claim `sessionId`).
   - `JwtAuthenticationGlobalFilter` (`gateway/src/main/java/com/test/backend/gateway/security/JwtAuthenticationGlobalFilter.java`) verifica firma e issuer, elimina cabeceras suplantables (`X-User-Email`, `X-User-Id`, `X-User-Roles`, `X-Workspace-Id`, `X-Session-Id`, `X-Actor`) y, cuando `gateway.session-check.enabled=true`, valida `GET /api/v1/security/sessions/{sessionId}/active` contra `backend-iam` con cache local de 5 segundos.
   - En el frontend, `SecurityAccessPageComponent` lista las sesiones activas y permite revocar sesiones remotas.

4. **Rate limiting en el edge Gateway y en la ingesta de telemetria**
   - `gateway/src/main/java/com/test/backend/gateway/security/RateLimitingFilter.java` aplica Bucket4j (`GlobalFilter`) por IP del cliente (`120` req/min por defecto, `gateway.rate-limit.capacity` / `refill-per-minute`), excluyendo `/actuator/**` y devolviendo HTTP `429 Too Many Requests`.
   - `backend-shared/src/main/java/com/test/backend/shared/infrastructure/filter/RateLimitingFilter.java` (y `src/main/java/com/test/backend/shared/infrastructure/filter/RateLimitingFilter.java`) aplica un `OncePerRequestFilter` con Bucket4j (`60` req/min por `X-Api-Key` o IP) sobre `/api/v1/telemetry/ingestion`, devolviendo HTTP `429` cuando se supera el limite.

5. **Auditoria centralizada de eventos `security.*` via Outbox y RabbitMQ**
   - `SecurityEventPublisher` (`backend-iam/src/main/java/com/test/backend/iam/application/internal/security/SecurityEventPublisher.java`) registra eventos `security.login.succeeded`, `security.login.failed`, `security.2fa.failed` y `security.session.revoked` (constantes en `MqTopology`, `backend-shared/src/main/java/com/test/backend/shared/infrastructure/messaging/MqTopology.java`) en `safelab_shared.event_outbox` con `schemaVersion = "1.0"`.
   - `SharedEventOutboxDispatcher` (con `outbox.dispatch-event-types=security.*` en `backend-iam`) entrega los eventos a `SecurityOutboxRabbitBridge` (`backend-iam/src/main/java/com/test/backend/iam/infrastructure/messaging/SecurityOutboxRabbitBridge.java`), que los publica en el topic exchange `safelab.events` con entrega persistente y cabecera `x-schema-version`.
   - `SecurityAuditConsumer` (`backend-compliance/src/main/java/com/test/backend/compliance/application/internal/eventhandlers/SecurityAuditConsumer.java`) escucha `compliance.security.audit` (enlazada a `security.#` con DLQ `compliance.security.audit.dlq`), valida `x-schema-version` (`"1.0"` o ausente), garantiza idempotencia mediante `ProcessedSecurityEvent` (`safelab_compliance.processed_events`) y persiste registros inmutables `AuditTrail` (`safelab_compliance.audit_trails`).

## Consecuencias

- Las cuentas cuentan con 2FA TOTP, bloqueo temporal ante fuerza bruta y revocacion efectiva de sesiones JWT activas.
- El API Gateway protege las rutas de negocio contra abuso por IP y contra cabeceras de identidad falsificadas sin depender sincronamente de IAM en el caso feliz mas alla de la verificacion cacheada de sesion.
- La auditoria de seguridad entre `backend-iam` y `backend-compliance` mantiene entrega at-least-once e idempotencia ante fallos del broker gracias al outbox y la DLQ (ADR-002, ADR-005).
- En entorno monolitico (`pom-monolith.xml`), las capacidades de 2FA, bloqueo, sesiones y correo residen en `src/main/java/com/test/backend/iam/**`, mientras la persistencia de auditoria asincrona entre servicios opera en la topologia de microservicios (`backend-iam` -> `RabbitMQ` -> `backend-compliance`).
