package com.test.backend.shared.interfaces.rest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/system")
public class SystemStatusController {

    @Value("${mqtt.enabled:false}")
    private boolean mqttEnabled = false;

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        String mqttStatus = mqttEnabled ? "MQTT_ENABLED" : "HTTP_MODE";
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "timestamp", Instant.now().toString(),
                "service", "safelab-backend-shared",
                "mqttEnabled", mqttEnabled,
                "mqttStatus", mqttStatus
        ));
    }
}
