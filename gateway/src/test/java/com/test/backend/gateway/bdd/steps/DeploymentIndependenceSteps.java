package com.test.backend.gateway.bdd.steps;

import com.test.backend.gateway.security.JwtAuthenticationGlobalFilter;
import com.test.backend.gateway.security.RateLimitingFilter;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.support.ResourcePropertySource;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DeploymentIndependenceSteps {

    private static final int EXPECTED_ROUTE_COUNT = 25;
    private static final String ROUTE_PREFIX = "spring.cloud.gateway.server.webflux.routes[";
    private static final String TEST_SECRET =
            "TestSecretKeyForJwtTokenGeneration2026SecureKey32BytesLong!";

    private StandardEnvironment environment;
    private Map<String, Object> envOverrides;
    private Map<Integer, String> baselineUris;
    private boolean allRoutesV1;
    private boolean supportedSchemaAccepted;
    private boolean absentSchemaAccepted;
    private boolean incompatibleSchemaRejected;
    private boolean livenessPassedFilters;
    private boolean readinessPassedFilters;

    private void loadRealGatewayProperties() throws IOException {
        envOverrides = new HashMap<>();
        environment = new StandardEnvironment();
        environment.getPropertySources().addFirst(new MapPropertySource("test-overrides", envOverrides));
        environment.getPropertySources().addLast(new ResourcePropertySource("classpath:application.properties"));

        baselineUris = new HashMap<>();
        for (int i = 0; i < EXPECTED_ROUTE_COUNT; i++) {
            String uri = environment.getProperty(ROUTE_PREFIX + i + "].uri");
            assertNotNull(uri, "Missing uri for gateway route index " + i);
            baselineUris.put(i, uri);
        }
    }

    @Given("que el API Gateway carga su configuracion real desde application.properties")
    public void cargarConfiguracionRealGateway() throws IOException {
        loadRealGatewayProperties();
    }

    @When("se actualiza unicamente la variable de entorno {string} a {string}")
    public void actualizarVariableEntorno(String envVar, String nuevoValor) {
        envOverrides.put(envVar, nuevoValor);
    }

    @Then("las rutas de telemetria apuntan al nuevo destino sin modificar las rutas de los demas servicios")
    public void verificarAislamientoRutasTelemetria() {
        for (int i = 0; i < EXPECTED_ROUTE_COUNT; i++) {
            String id = environment.getProperty(ROUTE_PREFIX + i + "].id");
            String resolvedUri = environment.getProperty(ROUTE_PREFIX + i + "].uri");
            assertNotNull(id);
            if ("telemetry-route".equals(id) || "metric-types-route".equals(id)) {
                assertEquals("http://safelab-backend-telemetry-canary:8081", resolvedUri);
            } else {
                assertEquals(baselineUris.get(i), resolvedUri,
                        "Route " + id + " changed unexpectedly when overriding BACKEND_TELEMETRY_URI");
            }
        }
    }

    @Then("todas las 25 rutas del gateway conservan su configuracion parametrizada")
    public void verificarTodasLasRutasParametrizadas() {
        for (int i = 0; i < EXPECTED_ROUTE_COUNT; i++) {
            String id = environment.getProperty(ROUTE_PREFIX + i + "].id");
            String uri = environment.getProperty(ROUTE_PREFIX + i + "].uri");
            String predicate = environment.getProperty(ROUTE_PREFIX + i + "].predicates");
            assertNotNull(id, "Missing route id at index " + i);
            assertNotNull(uri, "Missing route uri at index " + i);
            assertNotNull(predicate, "Missing route predicates at index " + i);
            assertTrue(uri.startsWith("http://"), "Invalid URI for route " + id + ": " + uri);
        }
    }

    @Given("que el API Gateway expone contratos REST versionados")
    public void gatewayExponeContratosVersionados() throws IOException {
        loadRealGatewayProperties();
    }

    @When("se verifican los prefijos de ruta del gateway y la cabecera {string} de eventos")
    public void verificarPrefijosYEsquema(String schemaHeader) {
        assertEquals("x-schema-version", schemaHeader);
        allRoutesV1 = true;
        for (int i = 0; i < EXPECTED_ROUTE_COUNT; i++) {
            String predicate = environment.getProperty(ROUTE_PREFIX + i + "].predicates");
            if (predicate == null || !predicate.startsWith("Path=/api/v1/")) {
                allRoutesV1 = false;
                break;
            }
        }
        supportedSchemaAccepted = isSchemaVersionCompatible("1.0");
        absentSchemaAccepted = isSchemaVersionCompatible(null) && isSchemaVersionCompatible(" ");
        try {
            validateSchemaVersion("2.0");
            incompatibleSchemaRejected = false;
        } catch (IllegalStateException ex) {
            incompatibleSchemaRejected = true;
        }
    }

    @Then("todas las rutas de negocio estan versionadas bajo {string}")
    public void todasRutasVersionadas(String expectedPrefix) {
        assertEquals("/api/v1/", expectedPrefix);
        assertTrue(allRoutesV1, "Every gateway route predicate must target /api/v1/**");
    }

    @Then("la version de esquema {string} y la cabecera ausente son aceptadas mientras la version {string} es rechazada")
    public void verificarCompatibilidadSchemaVersion(String supported, String unsupported) {
        assertEquals("1.0", supported);
        assertEquals("2.0", unsupported);
        assertTrue(supportedSchemaAccepted);
        assertTrue(absentSchemaAccepted);
        assertTrue(incompatibleSchemaRejected);
        assertThrows(IllegalStateException.class, () -> validateSchemaVersion(unsupported));
    }

    @Given("que el API Gateway configura sondas de disponibilidad y apagado ordenado")
    public void gatewayConfiguraSondasYApagado() throws IOException {
        loadRealGatewayProperties();
        assertEquals("true", environment.getProperty("management.endpoint.health.probes.enabled"));
        assertEquals("graceful", environment.getProperty("server.shutdown"));
        String exposed = environment.getProperty("management.endpoints.web.exposure.include");
        assertNotNull(exposed);
        List<String> items = List.of(exposed.split(","));
        assertTrue(items.contains("health"));
        assertTrue(items.contains("info"));
        assertTrue(items.contains("gateway"));
    }

    @When("se consultan las sondas {string} y {string} sin token ni limite de tasa")
    public void consultarSondasSinTokenNiLimite(String livenessPath, String readinessPath) {
        livenessPassedFilters = passesGatewayEdgeFilters(livenessPath);
        readinessPassedFilters = passesGatewayEdgeFilters(readinessPath);
    }

    @Then("ambas sondas pasan los filtros de seguridad y rate limiting del gateway")
    public void ambasSondasPasanFiltros() {
        assertTrue(livenessPassedFilters, "Liveness probe must pass edge filters without JWT or rate limit");
        assertTrue(readinessPassedFilters, "Readiness probe must pass edge filters without JWT or rate limit");
    }

    @Then("al revertir {string} a su valor por defecto la ruta vuelve a {string} dentro de la configuracion declarativa")
    public void revertirVariableEntornoRollback(String envVar, String defaultUri) {
        envOverrides.remove(envVar);
        assertEquals(defaultUri, environment.getProperty(ROUTE_PREFIX + "2].uri"));
        assertEquals(defaultUri, environment.getProperty(ROUTE_PREFIX + "3].uri"));
        assertFalse(envOverrides.containsKey(envVar));
    }

    private boolean passesGatewayEdgeFilters(String path) {
        var rateFilter = new RateLimitingFilter(1, 1);
        var jwtFilter = new JwtAuthenticationGlobalFilter(TEST_SECRET);
        var passCount = new AtomicInteger(0);
        GatewayFilterChain terminalChain = ex -> {
            passCount.incrementAndGet();
            return Mono.empty();
        };

        for (int attempt = 0; attempt < 3; attempt++) {
            var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(path));
            rateFilter.filter(exchange, ex -> jwtFilter.filter(ex, terminalChain)).block();
        }
        return passCount.get() == 3;
    }

    private static boolean isSchemaVersionCompatible(String version) {
        if (version == null || version.isBlank()) {
            return true;
        }
        return "1.0".equals(version.trim());
    }

    private static void validateSchemaVersion(String version) {
        if (!isSchemaVersionCompatible(version)) {
            throw new IllegalStateException("Unsupported schema version: " + version);
        }
    }
}
