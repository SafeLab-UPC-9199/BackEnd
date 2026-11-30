package com.test.safelab.e2e;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class HealthAndSwaggerTest extends BaseSeleniumTest {

    @Test
    void actuatorHealthAndSwaggerUiRenderCleanly() throws Exception {
        HttpResponse<String> health = apiRequest("GET", "/actuator/health", null, null);
        assertEquals(200, health.statusCode());
        assertTrue(health.body().contains("\"status\":\"UP\""));

        driver.get(API_URL + "/swagger/swagger-ui/index.html");
        wait.until(d -> !d.findElements(By.cssSelector(".opblock")).isEmpty());
        assertTrue(driver.getTitle().contains("Swagger UI"));
        assertTrue(getSevereConsoleErrors().isEmpty());
    }

    @Test
    void apiErrorContractMatchesSchemaAcrossStatusCodes() throws Exception {
        String email = "qa_err_" + UUID.randomUUID().toString().substring(0, 8) + "@safelab.test";
        String pass = "Password123!";

        HttpResponse<String> r401NoAuth = apiRequest("GET", "/api/v1/laboratories", null, null);
        assertEquals(401, r401NoAuth.statusCode());
        assertApiErrorShape(r401NoAuth.body(), 401);

        HttpResponse<String> signUp = apiRequest("POST", "/api/v1/authentication/sign-up",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\",\"fullName\":\"QA Error\",\"roles\":[\"ROLE_ADMIN\"]}", null);
        assertEquals(201, signUp.statusCode());
        assertFalse(signUp.body().contains("ROLE_ADMIN"));

        HttpResponse<String> r409 = apiRequest("POST", "/api/v1/authentication/sign-up",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\",\"fullName\":\"QA Error\",\"roles\":[\"ROLE_USER\"]}", null);
        assertEquals(409, r409.statusCode());
        assertApiErrorShape(r409.body(), 409);

        String code = fetchConfirmationCode(email);
        HttpResponse<String> confirm = apiRequest("POST", "/api/v1/authentication/confirm-account",
                "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}", null);
        assertEquals(200, confirm.statusCode());

        HttpResponse<String> signIn = apiRequest("POST", "/api/v1/authentication/sign-in",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\"}", null);
        assertEquals(200, signIn.statusCode());
        String token = extractJsonString(signIn.body(), "token");

        HttpResponse<String> r400 = apiRequest("POST", "/api/v1/laboratories", "{}", token);
        assertEquals(400, r400.statusCode());
        assertApiErrorShape(r400.body(), 400);

        HttpResponse<String> r403 = apiRequest("DELETE", "/api/v1/authentication/clean-test-users", null, token);
        assertEquals(403, r403.statusCode());
        assertApiErrorShape(r403.body(), 403);

        HttpResponse<String> r404 = apiRequest("GET", "/api/v1/laboratories/999999", null, token);
        assertEquals(404, r404.statusCode());
        assertApiErrorShape(r404.body(), 404);

        HttpResponse<String> r401BadCreds = apiRequest("POST", "/api/v1/authentication/sign-in",
                "{\"email\":\"" + email + "\",\"password\":\"WrongPass99!\"}", null);
        assertEquals(401, r401BadCreds.statusCode());
        assertApiErrorShape(r401BadCreds.body(), 401);

        for (int i = 0; i < 4; i++) {
            apiRequest("POST", "/api/v1/authentication/sign-in",
                    "{\"email\":\"" + email + "\",\"password\":\"WrongPass99!\"}", null);
        }
        HttpResponse<String> r423 = apiRequest("POST", "/api/v1/authentication/sign-in",
                "{\"email\":\"" + email + "\",\"password\":\"WrongPass99!\"}", null);
        assertEquals(423, r423.statusCode());
        assertApiErrorShape(r423.body(), 423);
    }

    protected static void assertApiErrorShape(String body, int expectedStatus) {
        assertTrue(body.contains("\"status\":" + expectedStatus), "Missing status in: " + body);
        assertTrue(body.contains("\"error\":"), "Missing error in: " + body);
        assertTrue(body.contains("\"message\":"), "Missing message in: " + body);
        assertTrue(body.contains("\"path\":"), "Missing path in: " + body);
        assertTrue(body.contains("\"timestamp\":"), "Missing timestamp in: " + body);
    }

    protected static String fetchConfirmationCode(String email) throws Exception {
        Process p = new ProcessBuilder("docker", "exec", "safelab-e2e-mysql", "mysql", "-N", "-s",
                "-u", "root", "-padmin", "-e",
                "SELECT confirmation_code FROM safelab_iam.users WHERE email='" + email + "';").start();
        String code = new String(p.getInputStream().readAllBytes()).trim();
        p.waitFor();
        return code;
    }

    protected static String extractJsonString(String json, String key) {
        String needle = "\"" + key + "\":\"";
        int start = json.indexOf(needle);
        assertTrue(start >= 0, "Missing key " + key + " in " + json);
        int valStart = start + needle.length();
        int valEnd = json.indexOf('"', valStart);
        return json.substring(valStart, valEnd);
    }
}
