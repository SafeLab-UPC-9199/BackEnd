package com.test.backend.shared.interfaces.rest;

import org.eclipse.paho.mqttv5.client.MqttClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemStatusControllerTest {

    @Mock
    private ObjectProvider<MqttClient> mqttClientProvider;

    @InjectMocks
    private SystemStatusController controller;

    @Test
    void returnsHttpModeWhenMqttDisabled() {
        ReflectionTestUtils.setField(controller, "mqttEnabled", false);

        ResponseEntity<Map<String, String>> response = controller.getSystemStatus();

        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("status", "HTTP_MODE", "mqttEnabled", "false"), response.getBody());
        verifyNoInteractions(mqttClientProvider);
    }

    @Test
    void returnsConnectedWhenMqttEnabledAndClientConnected() {
        MqttClient mqttClient = mock(MqttClient.class);
        when(mqttClient.isConnected()).thenReturn(true);
        when(mqttClientProvider.getIfAvailable()).thenReturn(mqttClient);

        ResponseEntity<Map<String, String>> response = controller.getSystemStatus();

        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("status", "CONNECTED", "mqttEnabled", "true"), response.getBody());
    }

    @Test
    void returnsDisconnectedWhenMqttEnabledAndClientNull() {
        when(mqttClientProvider.getIfAvailable()).thenReturn(null);

        ResponseEntity<Map<String, String>> response = controller.getSystemStatus();

        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("status", "DISCONNECTED", "mqttEnabled", "true"), response.getBody());
    }

    @Test
    void returnsDisconnectedWhenMqttEnabledAndClientDisconnected() {
        MqttClient mqttClient = mock(MqttClient.class);
        when(mqttClient.isConnected()).thenReturn(false);
        when(mqttClientProvider.getIfAvailable()).thenReturn(mqttClient);

        ResponseEntity<Map<String, String>> response = controller.getSystemStatus();

        assertEquals(200, response.getStatusCode().value());
        assertEquals(Map.of("status", "DISCONNECTED", "mqttEnabled", "true"), response.getBody());
    }
}
