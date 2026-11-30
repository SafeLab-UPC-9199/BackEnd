package com.test.safelab.e2e;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.By;
import org.openqa.selenium.WebElement;

import java.net.http.HttpResponse;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RegistrationAndLockoutTest extends BaseSeleniumTest {

    @Test
    void registerAutofillA11yConfirmAndLockoutInBrowser() throws Exception {
        String email = "qa_reg_" + UUID.randomUUID().toString().substring(0, 8) + "@safelab.test";
        String pass = "Password123!";

        driver.get(UI_URL + "/register");
        WebElement fullNameInput = waitVisible(By.id("register-fullname"));
        WebElement emailInput = driver.findElement(By.id("register-email"));
        WebElement passInput = driver.findElement(By.id("register-password"));
        WebElement confirmPassInput = driver.findElement(By.id("register-confirm-password"));
        WebElement togglePass = driver.findElement(By.id("toggle-password"));
        WebElement toggleConfirm = driver.findElement(By.id("toggle-confirm-password"));

        assertEquals("name", fullNameInput.getAttribute("autocomplete"));
        assertEquals("username", emailInput.getAttribute("autocomplete"));
        assertEquals("new-password", passInput.getAttribute("autocomplete"));
        assertEquals("new-password", confirmPassInput.getAttribute("autocomplete"));
        assertEquals("false", togglePass.getAttribute("aria-pressed"));
        assertEquals("false", toggleConfirm.getAttribute("aria-pressed"));
        togglePass.click();
        assertEquals("true", togglePass.getAttribute("aria-pressed"));
        togglePass.click();

        fullNameInput.sendKeys("QA Reg User");
        emailInput.sendKeys(email);
        passInput.sendKeys(pass);
        confirmPassInput.sendKeys(pass);
        driver.findElement(By.id("sign-up-btn")).click();

        wait.until(d -> d.getCurrentUrl().contains("/login") && d.getCurrentUrl().contains("confirmed=true"));
        WebElement banner = waitVisible(By.cssSelector(".login-success-message[role='status']"));
        assertFalse(banner.getText().isBlank());

        HttpResponse<String> dup = apiRequest("POST", "/api/v1/authentication/sign-up",
                "{\"email\":\"" + email + "\",\"password\":\"" + pass + "\",\"fullName\":\"QA Reg User\",\"roles\":[\"ROLE_USER\"]}", null);
        assertEquals(409, dup.statusCode());

        WebElement loginEmailInput = waitVisible(By.id("login-email"));
        loginEmailInput.clear();
        loginEmailInput.sendKeys(email);
        driver.findElement(By.id("login-password")).sendKeys(pass);
        driver.findElement(By.id("sign-in-btn")).click();
        wait.until(d -> !d.getCurrentUrl().contains("/login"));

        waitClickable(By.id("logout-btn")).click();
        wait.until(d -> d.getCurrentUrl().contains("/login"));

        for (int i = 0; i < 6; i++) {
            WebElement loginEmail = waitVisible(By.id("login-email"));
            loginEmail.clear();
            loginEmail.sendKeys(email);
            WebElement loginPass = driver.findElement(By.id("login-password"));
            loginPass.clear();
            loginPass.sendKeys("WrongPass!" + i);
            driver.findElement(By.id("sign-in-btn")).click();
            Thread.sleep(350);
        }
        WebElement alertBox = waitVisible(By.cssSelector("[role='alert']"));
        String alertText = alertBox.getText().toLowerCase();
        assertTrue(alertText.contains("lock") || alertText.contains("bloque") || alertText.contains("423") || alertText.contains("attempt") || alertText.contains("intent"),
                "Expected lockout feedback, got: " + alertBox.getText());
    }
}
