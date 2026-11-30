# ADR-007: Despliegue independiente por servicio y plataforma objetivo (Iteración 3 / QAS-07)

**Estado:** Aceptado  
**Fecha:** 2026-11-29  
**Decisores:** Equipo de desarrollo SafeLab  
**Revisa:** ADR-001 (microservicios físicos), ADR-005 (RabbitMQ/DLQ), ADR-006 (edge gateway)

## Contexto

Para cumplir `QAS-07` (modificabilidad y despliegue independiente en menos de 30 minutos sin romper contratos entre servicios), el repositorio necesitaba resolver tres decisiones abiertas tras las Iteraciones 1 y 2:

1. **Plataforma objetivo única**: coexistían referencias a AWS y Render sin un blueprint reproducible (`render.yaml`) ni pipeline CI/CD.
2. **Versionado explícito de contratos**: las rutas REST ya usaban `/api/v1/**`, pero el campo `SharedEventOutbox.schemaVersion` (`"1.0"`) no viajaba en los mensajes AMQP ni era validado por los consumidores.
3. **Sondas de disponibilidad, apagado ordenado y rollback**: `/actuator/info` carecía de `build-info`, los servicios no habilitaban probes liveness/readiness ni `server.shutdown=graceful`, y el `gateway` fijaba las URIs internas sin parametrización por entorno.

## Decisión

1. **Render como plataforma objetivo (`render.yaml`) + CI por servicio (`.github/workflows/ci-services.yml`)**
   - Se adopta **Render** (blueprint `render.yaml`, Docker Web Service `safelab-backend` + Static Site para frontend) frente a AWS ECS/EKS por costo cero en entorno académico, TLS gestionado y despliegue declarativo desde Git.
   - El `gateway` parametriza las 25 rutas (`${BACKEND_*_URI:http://safelab-backend-*:808x}`) y `CORS_ALLOWED_ORIGINS` para permitir despliegues independientes o blue-green sin recompilar la imagen.
   - `.github/workflows/ci-services.yml` usa `dorny/paths-filter` para ejecutar pruebas, empaquetado Maven (`-pl <modulo> -am`) y build Docker únicamente para los módulos modificados, más el job `monolith-render` sobre `pom-monolith.xml`.

2. **Versionado de contratos REST y asíncronos (`x-schema-version` + `/api/v1`)**
   - Contratos síncronos bajo `/api/v1/**` y errores estandarizados mediante `ApiErrorResource` (`GlobalExceptionHandler`) documentados en OpenAPI. Solo se permiten cambios aditivos compatibles dentro de `v1`; cambios incompatibles requieren `/api/v2`.
   - Contratos asíncronos sobre RabbitMQ (`OutboxRabbitPublisher` y `SecurityOutboxRabbitBridge`) propagan la cabecera AMQP `x-schema-version` desde `SharedEventOutbox.schemaVersion` (`"1.0"`).
   - Los consumidores (`TemperatureReadingEventHandler`, `SecurityAuditConsumer`) validan `x-schema-version` aceptando `"1.0"` o cabecera ausente (compatibilidad hacia atrás) y rechazando versiones incompatibles hacia la DLQ (ADR-005).

3. **Probes de salud, metadatos de build y rollback**
   - `pom.xml` ejecuta `spring-boot:build-info` para exponer versión y timestamp en `/actuator/info`.
   - Todos los servicios habilitan `management.endpoint.health.probes.enabled=true` (`/actuator/health/liveness` y `/actuator/health/readiness`) y `server.shutdown=graceful`.
   - `backend-iam` permite `/actuator/health/**` y `/actuator/info` en `WebSecurityConfiguration`.
   - `docker-compose.yml` define `healthcheck` en MySQL, Mosquitto, RabbitMQ, Gateway y todos los microservicios con `depends_on: condition: service_healthy`.
   - **Rollback**: en Render se ejecuta rollback instantáneo al deploy/imagen anterior inmutable; en multi-servicio, las URIs parametrizadas del `gateway` permiten revertir un servicio sin tocar el resto, y los mensajes fallidos permanecen en las DLQ para replay controlado.

## Consecuencias

- Cada microservicio y el artefacto Render se validan y empaquetan de forma aislada en CI en pocos minutos.
- El gateway y los consumidores toleran despliegues escalonados sin pérdida de mensajes ni caídas por orden de arranque.
- La parametrización de URIs en `gateway` mantiene abierta la portabilidad futura hacia Kubernetes o ECS sin cambios de código.
