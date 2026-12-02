# Context Map - Bounded Contexts de SafeLab

## Contexto General

SafeLab es un sistema de monitoreo y gestion de laboratorios con sensores IoT. El dominio se descompone en los siguientes bounded contexts:

```
+-------------------+   OpenFeign + CB/Retry    +-------------------+
|     TELEMETRY     | ------------------------> |    AUTOMATION     |
|   (Ingesta IoT)   |   SensorConfiguration     | (Reglas/Umbrales) |
+---------+---------+                           +-------------------+
          |
          | RabbitMQ (Outbox: TemperatureReadingRecorded)
          v
+-------------------+                           +-------------------+
|      ALERTS       |                           |       LABS        |
| (Alertas/Inc.)    |                           |  (Activos/Labs)   |
+-------------------+                           +-------------------+

+-------------------+   RabbitMQ (Outbox: security.*)   +-------------------+
|        IAM        | --------------------------------> |    COMPLIANCE     |
| (Auth/Seguridad)  |   SecurityAuditConsumer           |   (Auditoria)     |
+---------+---------+                                   +-------------------+
          |
          | JWT HS256 + /api/v1/security/sessions/{id}/active
          v
+-------------------+   Headers X-User-* / X-Workspace-Id   +-------------------+
|    API GATEWAY    | ------------------------------------> |  MICROSERVICIOS   |
| (JwtAuth + Rate)  |   RequestIdentity (backend-shared)    | (Todos los BC)    |
+-------------------+                                       +-------------------+

+-------------------+
|      HISTORY      |  (Consulta/gestion REST de registros historicos)
+-------------------+
```

## Relaciones entre Contextos

| Contexto Origen | Contexto Destino | Tipo de Relacion | Patron | Mecanismo real en codigo |
|---|---|---|---|---|
| Telemetry | Automation | Consumidor -> Proveedor (Sincrono) | Customer-Supplier / Anticorruption | OpenFeign + Resilience4j (`@CircuitBreaker(name = "labs-service")` y `@Retry(name = "labs-service")` con fallback `ingestFallback`): `SensorConfigurationClient` -> `GET /api/v1/sensor-configurations/{unit}` (`dismiss404 = true`) |
| Telemetry | Alerts | Publicador -> Suscriptor (Asincrono) | Customer-Supplier / Published Language | `SharedEventOutbox` -> `OutboxRabbitPublisher` -> RabbitMQ `safelab.events` (`telemetry.temperature.reading.recorded`, `x-schema-version: 1.0`) -> `TemperatureReadingEventHandler` (`alerts.temperature.reading.recorded` + DLQ) |
| IAM | Compliance | Publicador -> Suscriptor (Asincrono) | Customer-Supplier / Published Language | `SecurityEventPublisher` -> `SharedEventOutbox` (`security.*`) -> `SecurityOutboxRabbitBridge` -> RabbitMQ `safelab.events` (`security.#`, `x-schema-version: 1.0`) -> `SecurityAuditConsumer` (`compliance.security.audit` + DLQ) -> `AuditTrail` |
| Gateway | IAM | Validador -> Proveedor | Conformist / Open Host Service | `JwtAuthenticationGlobalFilter` valida JWT HS256 localmente y verifica sesiones activas via `GET /api/v1/security/sessions/{sessionId}/active` (cache 5s) |
| IAM / Gateway | Todos los BC | Soporte transversal | Open Host Service | JWT emitido por `TokenServiceImpl` con `sub`, `roles`, `workspaceId` y `sessionId`; el Gateway limpia cabeceras suplantables e inyecta `X-User-Email`, `X-User-Roles`, `X-Workspace-Id`, `X-Session-Id` consumidos por `RequestIdentity` (`backend-shared`) |
| IAM | Automation | Lector best-effort | Partnership / Shared DB lookup | `UserCommandServiceImpl.resolveWorkspaceId` consulta `safelab_automation.user_profiles` para poblar la claim `workspaceId` en el token |
| Labs, History, Automation, Shared | Gateway / Frontend | Proveedores autonomos | Open Host Service | APIs REST versionadas bajo `/api/v1/**` enrutadas por `gateway/src/main/resources/application.properties` |

## Upstream/Downstream

- **Upstream:** Automation (provee configuracion de sensores via `/api/v1/sensor-configurations/{unit}`), IAM (provee identidad, JWT, 2FA, sesiones y eventos `security.*`), Telemetry (publica `TemperatureReadingRecorded`), Gateway (enruta `/api/v1/**` y aplica JWT + rate limiting).
- **Downstream:** Telemetry (consume configuracion de sensores de Automation con Circuit Breaker), Alerts (consume `TemperatureReadingRecorded` de Telemetry), Compliance (consume eventos `security.#` de IAM y los persiste como `AuditTrail` idempotentes).

## Shared Kernel

- `shared-kernel`: DTOs de integracion (`SensorConfigurationDTO`), eventos de dominio (`TemperatureReadingRecorded`, `UserRegisteredEvent`, `AlertGeneratedEvent`, `IncidentCreatedEvent`, etc.) y entidades base (`AuditableAbstractAggregateRoot`, `AuditableModel`, `SharedEventOutbox`).
- `backend-shared`: infraestructura compartida (`MqTopology`, `SharedEventOutboxDispatcher`, `RequestIdentity`, `GlobalExceptionHandler`, `ApiErrorResource`, `RateLimitingFilter`, `CorrelationIdFilter`, `SystemStatusController`).
