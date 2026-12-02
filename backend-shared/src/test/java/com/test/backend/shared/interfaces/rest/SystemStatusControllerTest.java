package com.test.backend.shared.interfaces.rest;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SystemStatusControllerTest {

    private final SystemStatusController controller = new SystemStatusController();

    @Test
    void returnsHttpModeWhenMqttDisabled() {
        ReflectionTestUtils.setField(controller, "mqttEnabled", false);

        ResponseEntity<Map<String, Object>> response = controller.status();

        assertEquals(200, response.getStatusCode().value());
        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        assertEquals("UP", body.get("status"));
        assertEquals("safelab-backend-shared", body.get("service"));
        assertEquals(false, body.get("mqttEnabled"));
        assertEquals("HTTP_MODE", body.get("mqttStatus"));
        assertNotNull(body.get("timestamp"));
    }

    @Test
    void returnsMqttEnabledWhenMqttEnabled() {
        ReflectionTestUtils.setField(controller, "mqttEnabled", true);

        ResponseEntity<Map<String, Object>> response = controller.status();

        assertEquals(200, response.getStatusCode().value());
        Map<String, Object> body = response.getBody();
        assertNotNull(body);
        assertEquals("UP", body.get("status"));
        assertEquals("safelab-backend-shared", body.get("service"));
        assertEquals(true, body.get("mqttEnabled"));
        assertEquals("MQTT_ENABLED", body.get("mqttStatus"));
        assertNotNull(body.get("timestamp"));
    }
}
