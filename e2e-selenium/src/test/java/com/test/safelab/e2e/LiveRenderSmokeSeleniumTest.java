package com.test.safelab.e2e;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.Dimension;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.WebElement;

import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;

class LiveRenderSmokeSeleniumTest extends BaseSeleniumTest {

    @Test
    void backendHealthOpenApiStructuredErrorsAndSwaggerRenderCleanly() throws Exception {
        HttpResponse<String> health = apiRequest("GET", "/actuator/health", null, null);
        assertEquals(200, health.statusCode());
        assertTrue(health.body().contains("\"status\":\"UP\""));

        HttpResponse<String> apiDocs = apiRequest("GET", "/v3/api-docs", null, null);
        assertEquals(200, apiDocs.statusCode());
        assertTrue(apiDocs.body().contains("/api/v1/security/status"));
        assertTrue(apiDocs.body().contains("ApiErrorResource"));

        HttpResponse<String> unauth = apiRequest("GET", "/api/v1/security/status", null, null);
        assertEquals(401, unauth.statusCode());
        assertTrue(unauth.body().contains("\"status\":401"));

        driver.get(API_URL + "/swagger/swagger-ui/index.html");
        wait.until(d -> !d.findElements(By.cssSelector(".opblock")).isEmpty());
        assertTrue(driver.getTitle().contains("Swagger UI"));
        assertTrue(getSevereConsoleErrors().isEmpty(), () -> "Swagger console errors: " + getSevereConsoleErrors());
    }

    @Test
    void frontendLoginAndRegisterRenderCleanlyAcrossDesktopAndMobile() {
        driver.manage().window().setSize(new Dimension(1280, 800));
        driver.get(UI_URL + "/login");
        wait.until(d -> d.getTitle().contains("| SafeLab"));
        assertEquals("username", waitVisible(By.id("login-email")).getAttribute("autocomplete"));
        assertEquals("current-password", driver.findElement(By.id("login-password")).getAttribute("autocomplete"));
        assertNoHorizontalOverflow();

        driver.manage().window().setSize(new Dimension(390, 844));
        assertNoHorizontalOverflow();

        driver.manage().window().setSize(new Dimension(1280, 800));
        driver.get(UI_URL + "/register");
        wait.until(d -> d.getTitle().contains("| SafeLab"));
        assertEquals("name", waitVisible(By.id("register-fullname")).getAttribute("autocomplete"));
        assertEquals("username", driver.findElement(By.id("register-email")).getAttribute("autocomplete"));
        assertEquals("new-password", driver.findElement(By.id("register-password")).getAttribute("autocomplete"));
        assertEquals("new-password", driver.findElement(By.id("register-confirm-password")).getAttribute("autocomplete"));

        WebElement togglePass = driver.findElement(By.id("toggle-password"));
        assertEquals("false", togglePass.getAttribute("aria-pressed"));
        togglePass.click();
        assertEquals("true", togglePass.getAttribute("aria-pressed"));
        togglePass.click();
        assertEquals("false", togglePass.getAttribute("aria-pressed"));
        assertNoHorizontalOverflow();

        driver.manage().window().setSize(new Dimension(390, 844));
        assertNoHorizontalOverflow();
        assertTrue(getSevereConsoleErrors().isEmpty(), () -> "Frontend console errors: " + getSevereConsoleErrors());
    }

    private void assertNoHorizontalOverflow() {
        Boolean fits = (Boolean) ((JavascriptExecutor) driver)
                .executeScript("return document.documentElement.scrollWidth <= document.documentElement.clientWidth;");
        assertEquals(Boolean.TRUE, fits);
    }
}
