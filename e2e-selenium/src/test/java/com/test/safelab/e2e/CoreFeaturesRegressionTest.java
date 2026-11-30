package com.test.safelab.e2e;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class CoreFeaturesRegressionTest extends BaseSeleniumTest {

    @Test
    void laboratoriesCreateDeleteAlertsHistoryAndDashboardRegression() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        String email = "qa_core_" + suffix + "@safelab.test";
        String pass = "Password123!";
        String labName = "QA Lab " + suffix;
        String labCode = "QA-" + suffix.toUpperCase();

        apiRequest("POST", "/api/v1/authentication/sign-up",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\",\"fullName\":\"QA Core\",\"roles\":[\"ROLE_USER\"]}", null);
        String code = HealthAndSwaggerTest.fetchConfirmationCode(email);
        apiRequest("POST", "/api/v1/authentication/confirm-account",
                "{\"email\":\"" + email + "\",\"code\":\"" + code + "\"}", null);

        driver.get(UI_URL + "/login");
        waitVisible(By.id("login-email")).sendKeys(email);
        driver.findElement(By.id("login-password")).sendKeys(pass);
        driver.findElement(By.id("sign-in-btn")).click();
        wait.until(d -> !d.getCurrentUrl().contains("/login"));

        driver.get(UI_URL + "/laboratories/add");
        waitVisible(By.id("lab-name")).sendKeys(labName);
        driver.findElement(By.id("lab-code")).sendKeys(labCode);
        for (String id : new String[]{"lab-type", "lab-building", "lab-floor"}) {
            driver.findElement(By.id(id)).click();
            wait.until(d -> d.findElements(By.cssSelector("mat-option")).size() > 1);
            driver.findElements(By.cssSelector("mat-option")).get(1).click();
        }
        driver.findElement(By.id("lab-room")).sendKeys("204");
        driver.findElement(By.id("lab-desc")).sendKeys("Selenium regression lab");
        WebElement saveBtn = waitClickable(By.xpath("//button[contains(.,'Guardar') or contains(.,'Save')]"));
        saveBtn.click();

        wait.until(d -> d.getCurrentUrl().endsWith("/laboratories"));
        wait.until(d -> d.findElement(By.tagName("body")).getText().contains(labName));

        WebElement detailLink = waitClickable(By.xpath("//a[contains(@href,'/laboratories/') and not(contains(@href,'/add'))]"));
        String detailHref = detailLink.getAttribute("href");
        String labId = detailHref.substring(detailHref.lastIndexOf('/') + 1);
        detailLink.click();
        wait.until(d -> d.getCurrentUrl().matches(".*/laboratories/\\d+"));
        waitVisible(By.xpath("//button[contains(.,'Editar') or contains(.,'Edit')]"));

        var signIn = apiRequest("POST", "/api/v1/authentication/sign-in",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\"}", null);
        assertEquals(200, signIn.statusCode());
        String token = HealthAndSwaggerTest.extractJsonString(signIn.body(), "token");
        var delResp = apiRequest("DELETE", "/api/v1/laboratories/" + labId, null, token);
        assertEquals(204, delResp.statusCode());

        driver.get(UI_URL + "/laboratories");
        wait.until(d -> d.getTitle().contains("| SafeLab"));
        wait.until(d -> !d.findElement(By.tagName("body")).getText().contains(labName));

        for (String route : List.of("/alerts", "/history", "/dashboard")) {
            driver.get(UI_URL + route);
            wait.until(d -> d.getTitle().contains("| SafeLab"));
            assertFalse(driver.findElements(By.cssSelector("[tabindex='0']")).isEmpty(), "Expected tabindex=0 on " + route);
        }

        assertTrue(getSevereConsoleErrors().isEmpty());
    }
}
