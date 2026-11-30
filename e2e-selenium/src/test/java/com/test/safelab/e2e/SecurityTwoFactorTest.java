package com.test.safelab.e2e;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SecurityTwoFactorTest extends BaseSeleniumTest {

    @Test
    void twoFactorSetupChallengeSessionsAuditAndDisable() throws Exception {
        String email = "qa_2fa_" + UUID.randomUUID().toString().substring(0, 8) + "@safelab.test";
        String pass = "Password123!";

        apiRequest("POST", "/api/v1/authentication/sign-up",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\",\"fullName\":\"QA 2FA\",\"roles\":[\"ROLE_USER\"]}", null);
        String confirmCode = HealthAndSwaggerTest.fetchConfirmationCode(email);
        apiRequest("POST", "/api/v1/authentication/confirm-account",
                "{\"email\":\"" + email + "\",\"code\":\"" + confirmCode + "\"}", null);

        HttpResponse<String> extraSession = apiRequest("POST", "/api/v1/authentication/sign-in",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\"}", null);
        assertEquals(200, extraSession.statusCode());

        driver.get(UI_URL + "/login");
        waitVisible(By.id("login-email")).sendKeys(email);
        driver.findElement(By.id("login-password")).sendKeys(pass);
        driver.findElement(By.id("sign-in-btn")).click();
        wait.until(d -> !d.getCurrentUrl().contains("/login"));

        driver.get(UI_URL + "/settings/security-access");
        waitVisible(By.xpath("//button[contains(.,'2FA')]")).click();

        String secret = wait.until(d -> d.findElements(By.cssSelector("code")).stream()
                .map(c -> c.getText().trim())
                .filter(t -> t.matches("^[A-Z2-7]{16,}$"))
                .findFirst()
                .orElse(null));
        assertNotNull(secret);

        waitVisible(By.id("totp-verify-code")).sendKeys(generateTotp(secret));
        driver.findElement(By.xpath("//button[contains(.,'Verificar') or contains(.,'Verify')]")).click();

        wait.until(d -> d.findElements(By.cssSelector("code")).stream()
                .anyMatch(c -> c.getText().matches("[A-Z0-9]{4}-[A-Z0-9]{4}")));
        long backupCount = driver.findElements(By.cssSelector("code")).stream()
                .filter(c -> c.getText().matches("[A-Z0-9]{4}-[A-Z0-9]{4}"))
                .count();
        assertEquals(8, backupCount);

        driver.findElement(By.id("logout-btn")).click();
        waitVisible(By.id("login-email")).sendKeys(email);
        driver.findElement(By.id("login-password")).sendKeys(pass);
        driver.findElement(By.id("sign-in-btn")).click();

        WebElement totpInput = waitVisible(By.id("login-totp-code"));
        assertEquals("one-time-code", totpInput.getAttribute("autocomplete"));
        totpInput.sendKeys(generateTotp(secret));
        driver.findElement(By.id("sign-in-btn")).click();
        wait.until(d -> !d.getCurrentUrl().contains("/login"));

        driver.get(UI_URL + "/settings/security-access");
        waitVisible(By.cssSelector("table"));
        assertTrue(driver.findElements(By.cssSelector("[tabindex='0']")).size() >= 2);
        assertTrue(driver.findElements(By.cssSelector("th[scope='col']")).size() >= 5);

        List<WebElement> revokeBtns = driver.findElements(By.xpath("//tr[not(contains(.,'Actual')) and not(contains(.,'Current'))]//button[contains(.,'Revocar') or contains(.,'Revoke')]"));
        assertFalse(revokeBtns.isEmpty());
        int beforeRevoke = revokeBtns.size();
        revokeBtns.get(0).click();
        wait.until(d -> d.findElements(By.xpath("//tr[not(contains(.,'Actual')) and not(contains(.,'Current'))]//button[contains(.,'Revocar') or contains(.,'Revoke')]")).size() < beforeRevoke);

        wait.ignoring(org.openqa.selenium.StaleElementReferenceException.class)
                .until(d -> {
                    List<WebElement> tables = d.findElements(By.tagName("table"));
                    return tables.size() >= 2 && !tables.get(1).getText().isBlank();
                });

        waitVisible(By.xpath("//button[contains(.,'Deshabilitar 2FA') or contains(.,'Disable 2FA')]")).click();
        waitVisible(By.id("disable-2fa-password")).sendKeys(pass);
        waitVisible(By.xpath("//button[contains(.,'Confirmar') or contains(.,'Confirm')]")).click();
        waitVisible(By.xpath("//button[contains(.,'Habilitar 2FA') or contains(.,'Enable 2FA')]"));

        assertTrue(getSevereConsoleErrors().isEmpty());
    }
}
