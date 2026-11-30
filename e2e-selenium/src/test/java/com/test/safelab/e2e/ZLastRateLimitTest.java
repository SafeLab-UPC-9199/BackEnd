package com.test.safelab.e2e;

import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ZLastRateLimitTest extends BaseSeleniumTest {

    @Test
    void rateLimitingReturns429ApiErrorResource() throws Exception {
        String email = "qa_rl_" + UUID.randomUUID().toString().substring(0, 8) + "@safelab.test";
        String pass = "Password123!";

        apiRequest("POST", "/api/v1/authentication/sign-up",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\",\"fullName\":\"QA Rate\",\"roles\":[\"ROLE_USER\"]}", null);
        String code = HealthAndSwaggerTest.fetchConfirmationCode(email);
        apiRequest("POST", "/api/v1/authentication/confirm-account",
                "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}", null);

        HttpResponse<String> signIn = apiRequest("POST", "/api/v1/authentication/sign-in",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\"}", null);
        assertEquals(200, signIn.statusCode());
        String token = HealthAndSwaggerTest.extractJsonString(signIn.body(), "token");

        HttpResponse<String> hit429 = null;
        for (int i = 0; i < 200; i++) {
            HttpResponse<String> r = apiRequest("GET", "/api/v1/laboratories", null, token);
            if (r.statusCode() == 429) {
                hit429 = r;
                break;
            }
        }
        assertNotNull(hit429, "Expected HTTP 429 within 200 requests");
        HealthAndSwaggerTest.assertApiErrorShape(hit429.body(), 429);
    }
}
