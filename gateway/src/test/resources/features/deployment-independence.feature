# language: es
@deployment @qas07
Característica: Despliegue independiente y contratos versionados (US-31, US-33, US-34)

  Como equipo de plataforma SafeLab
  Quiero validar las rutas parametrizadas del gateway, las sondas de salud, el apagado ordenado y el versionado de contratos
  Para desplegar y revertir microservicios de forma independiente sin interrumpir el resto de la plataforma

  Escenario: Aislamiento de rutas y despliegue independiente por servicio (US-31)
    Dado que el API Gateway carga su configuracion real desde application.properties
    Cuando se actualiza unicamente la variable de entorno "BACKEND_TELEMETRY_URI" a "http://safelab-backend-telemetry-canary:8081"
    Entonces las rutas de telemetria apuntan al nuevo destino sin modificar las rutas de los demas servicios
    Y todas las 25 rutas del gateway conservan su configuracion parametrizada

  Escenario: Compatibilidad y versionado de contratos REST y de eventos (US-33)
    Dado que el API Gateway expone contratos REST versionados
    Cuando se verifican los prefijos de ruta del gateway y la cabecera "x-schema-version" de eventos
    Entonces todas las rutas de negocio estan versionadas bajo "/api/v1/"
    Y la version de esquema "1.0" y la cabecera ausente son aceptadas mientras la version "2.0" es rechazada

  Escenario: Sondas de salud, apagado ordenado y capacidad de rollback (US-34)
    Dado que el API Gateway configura sondas de disponibilidad y apagado ordenado
    Cuando se consultan las sondas "/actuator/health/liveness" y "/actuator/health/readiness" sin token ni limite de tasa
    Entonces ambas sondas pasan los filtros de seguridad y rate limiting del gateway
    Y al revertir "BACKEND_TELEMETRY_URI" a su valor por defecto la ruta vuelve a "http://safelab-backend-telemetry:8081" dentro de la configuracion declarativa
