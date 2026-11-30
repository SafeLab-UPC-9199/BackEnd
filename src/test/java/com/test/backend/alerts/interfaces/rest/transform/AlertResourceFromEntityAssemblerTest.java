package com.test.backend.alerts.interfaces.rest.transform;

import com.test.backend.alerts.domain.model.aggregates.Alert;
import com.test.backend.automation.domain.model.aggregates.EquipmentThreshold;
import com.test.backend.automation.domain.model.aggregates.SensorConfiguration;
import com.test.backend.labs.domain.model.aggregates.Laboratory;
import com.test.backend.telemetry.domain.model.aggregates.MetricType;
import com.test.backend.telemetry.domain.model.aggregates.SensorReading;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class AlertResourceFromEntityAssemblerTest {

    @Test
    void enrichesAlertWithoutSensorOrMetricsAndAvoidsDuplicateFloorPrefix() {
        var lab = new Laboratory();
        lab.setName("Bio-Safety Lab Prueba");
        lab.setBuilding("Building A");
        lab.setFloor("Floor 2");
        lab.setRoomNumber("204");

        var alert = new Alert();
        alert.setLaboratory(lab);
        alert.setTitle("Revision preventiva de sensor");
        alert.setDescription("Lectura de calibracion");
        alert.setSeverity("WARNING");
        alert.setStatus("Open");

        var sensor = new SensorConfiguration();
        sensor.setSensorName("Temp Sensor Prueba 01");
        sensor.setType("temperature");
        sensor.setUnit("PRU-TEMP-01");
        sensor.setStatus("Online");
        sensor.setMinThreshold(18.0);
        sensor.setMaxThreshold(26.0);
        sensor.setCalibrationDate(LocalDate.of(2026, 11, 29));

        var equipment = new EquipmentThreshold();
        equipment.setName("Incubadora CO2-A1");
        equipment.setUnit("°C");
        equipment.setMinThreshold(18.0);
        equipment.setMaxThreshold(26.0);

        var metricType = new MetricType();
        metricType.setKey("temperature");
        metricType.setUnit("°C");

        var reading = new SensorReading(sensor, lab, metricType, 22.9, LocalDateTime.now());

        var resource = AlertResourceFromEntityAssembler.toResourceFromEntity(alert, sensor, reading, equipment);

        assertEquals("Building A - Floor 2 - Room 204", resource.labLocation());
        assertEquals("Temp Sensor Prueba 01", resource.sensorName());
        assertEquals("Incubadora CO2-A1", resource.equipmentName());
        assertEquals("22.90°C", resource.metrics().stream().filter(m -> "currentValue".equals(m.label())).findFirst().orElseThrow().value());
        assertEquals("26.00°C", resource.metrics().stream().filter(m -> "threshold".equals(m.label())).findFirst().orElseThrow().value());
        assertEquals("0.00°C", resource.metrics().stream().filter(m -> "exceededBy".equals(m.label())).findFirst().orElseThrow().value());
        assertEquals("2026-11-29", resource.metrics().stream().filter(m -> "lastCalibration".equals(m.label())).findFirst().orElseThrow().value());
    }
}
