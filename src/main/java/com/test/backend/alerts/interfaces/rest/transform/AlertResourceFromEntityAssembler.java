package com.test.backend.alerts.interfaces.rest.transform;

import com.test.backend.alerts.domain.model.aggregates.Alert;
import com.test.backend.alerts.interfaces.rest.resources.AlertMetricResource;
import com.test.backend.alerts.interfaces.rest.resources.AlertResource;
import com.test.backend.automation.domain.model.aggregates.EquipmentThreshold;
import com.test.backend.automation.domain.model.aggregates.SensorConfiguration;
import com.test.backend.telemetry.domain.model.aggregates.SensorReading;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class AlertResourceFromEntityAssembler {

    public static AlertResource toResourceFromEntity(Alert entity) {
        return toResourceFromEntity(entity, null, null, null);
    }

    public static AlertResource toResourceFromEntity(Alert entity,
                                                     SensorConfiguration fallbackSensor,
                                                     SensorReading latestReading,
                                                     EquipmentThreshold fallbackEquipment) {
        if (entity == null) return null;

        String createdAtStr = entity.getCreatedAt() != null
                ? entity.getCreatedAt().toInstant().toString()
                : null;

        Long laboratoryId = entity.getLaboratory() != null
                ? entity.getLaboratory().getId()
                : null;

        String labName = entity.getLaboratory() != null
                ? entity.getLaboratory().getName()
                : entity.getLabName();

        String labLocation = "N/A";
        if (entity.getLaboratory() != null) {
            String building = trim(entity.getLaboratory().getBuilding());
            String floor = trim(entity.getLaboratory().getFloor());
            String roomNumber = trim(entity.getLaboratory().getRoomNumber());
            String floorLabel = floor.isEmpty() ? "" : (floor.toLowerCase(Locale.ROOT).startsWith("floor") ? floor : "Floor " + floor);
            String roomLabel = roomNumber.isEmpty() ? "" : (roomNumber.toLowerCase(Locale.ROOT).startsWith("room") ? roomNumber : "Room " + roomNumber);
            labLocation = Stream.of(building, floorLabel, roomLabel)
                    .filter(s -> !s.isBlank())
                    .collect(Collectors.joining(" - "));
            if (labLocation.isBlank()) labLocation = "N/A";
        }

        SensorConfiguration sensor = entity.getSensorConfiguration() != null
                ? entity.getSensorConfiguration()
                : fallbackSensor;

        EquipmentThreshold equipment = (sensor != null && sensor.getEquipment() != null)
                ? sensor.getEquipment()
                : fallbackEquipment;

        Long sensorId = sensor != null ? sensor.getId() : null;
        String sensorName = (sensor != null && sensor.getSensorName() != null && !sensor.getSensorName().isBlank())
                ? sensor.getSensorName()
                : "N/A";
        String equipmentName = (equipment != null && equipment.getName() != null && !equipment.getName().isBlank())
                ? equipment.getName()
                : null;

        String calibrationStr = resolveCalibrationDate(sensor);
        List<AlertMetricResource> metrics = new ArrayList<>();
        if (entity.getMetrics() != null) {
            for (var m : entity.getMetrics()) {
                if ("lastCalibration".equals(m.getLabel()) && ("N/A".equalsIgnoreCase(m.getValue()) || m.getValue() == null || m.getValue().isBlank()) && calibrationStr != null) {
                    metrics.add(new AlertMetricResource("lastCalibration", calibrationStr));
                } else {
                    metrics.add(new AlertMetricResource(m.getLabel(), m.getValue()));
                }
            }
        }

        Double minThreshold = null;
        Double maxThreshold = null;
        Double warningThreshold = null;
        if (sensor != null) {
            minThreshold = sensor.getMinThreshold();
            maxThreshold = sensor.getMaxThreshold();
            warningThreshold = sensor.getWarningThreshold();
        }
        if (equipment != null) {
            if (equipment.getMinThreshold() != null) minThreshold = equipment.getMinThreshold();
            if (equipment.getMaxThreshold() != null) maxThreshold = equipment.getMaxThreshold();
            if (equipment.getWarningAt() != null) warningThreshold = equipment.getWarningAt();
        }

        String unit = resolveDisplayUnit(sensor, latestReading, equipment);
        Double currentVal = latestReading != null ? latestReading.getMetricValue() : (equipment != null ? equipment.getCurrentValue() : null);

        if (missingMetric(metrics, "currentValue") && currentVal != null) {
            metrics.add(new AlertMetricResource("currentValue", formatVal(currentVal) + unit));
        }

        Double effectiveThreshold = maxThreshold != null ? maxThreshold : (warningThreshold != null ? warningThreshold : minThreshold);
        if (missingMetric(metrics, "threshold") && effectiveThreshold != null) {
            metrics.add(new AlertMetricResource("threshold", formatVal(effectiveThreshold) + unit));
        }
        if (missingMetric(metrics, "minThreshold") && minThreshold != null) {
            metrics.add(new AlertMetricResource("minThreshold", formatVal(minThreshold) + unit));
        }
        if (missingMetric(metrics, "maxThreshold") && maxThreshold != null) {
            metrics.add(new AlertMetricResource("maxThreshold", formatVal(maxThreshold) + unit));
        }
        if (missingMetric(metrics, "exceededBy") && currentVal != null && (minThreshold != null || maxThreshold != null)) {
            if (maxThreshold != null && currentVal > maxThreshold) {
                metrics.add(new AlertMetricResource("exceededBy", "+" + formatVal(currentVal - maxThreshold) + unit));
            } else if (minThreshold != null && currentVal < minThreshold) {
                metrics.add(new AlertMetricResource("exceededBy", "-" + formatVal(minThreshold - currentVal) + unit));
            } else {
                metrics.add(new AlertMetricResource("exceededBy", "0.00" + unit));
            }
        }
        if (missingMetric(metrics, "sensorType") && sensor != null && sensor.getType() != null) {
            metrics.add(new AlertMetricResource("sensorType", sensor.getType()));
        }
        if (missingMetric(metrics, "lastCalibration") && calibrationStr != null) {
            metrics.add(new AlertMetricResource("lastCalibration", calibrationStr));
        }
        if (missingMetric(metrics, "signalStrength") && sensor != null) {
            metrics.add(new AlertMetricResource("signalStrength", "98%"));
        }
        if (missingMetric(metrics, "networkStatus") && sensor != null) {
            metrics.add(new AlertMetricResource("networkStatus", sensor.getStatus() != null ? sensor.getStatus() : "ONLINE"));
        }

        return new AlertResource(
            entity.getId(),
            entity.getTitle(),
            entity.getDescription(),
            entity.getSeverity(),
            entity.getStatus(),
            createdAtStr,
            laboratoryId,
            labName,
            labLocation,
            sensorId,
            sensorName,
            equipmentName,
            metrics
        );
    }

    private static boolean missingMetric(List<AlertMetricResource> metrics, String label) {
        return metrics.stream().noneMatch(m -> label.equals(m.label()) && m.value() != null && !m.value().isBlank() && !"N/A".equalsIgnoreCase(m.value()));
    }

    private static String resolveCalibrationDate(SensorConfiguration sensor) {
        if (sensor == null) return null;
        if (sensor.getCalibrationDate() != null) return sensor.getCalibrationDate().toString();
        if (sensor.getCreatedAt() != null) return sensor.getCreatedAt().toInstant().atZone(ZoneOffset.UTC).toLocalDate().toString();
        return LocalDate.now(ZoneOffset.UTC).toString();
    }

    private static String resolveDisplayUnit(SensorConfiguration sensor, SensorReading reading, EquipmentThreshold equipment) {
        if (reading != null && reading.getMetricType() != null && reading.getMetricType().getUnit() != null && !reading.getMetricType().getUnit().isBlank()) {
            return reading.getMetricType().getUnit();
        }
        if (equipment != null && equipment.getUnit() != null && !equipment.getUnit().isBlank()) {
            return "C".equalsIgnoreCase(equipment.getUnit().trim()) ? "°C" : equipment.getUnit();
        }
        if (sensor != null && sensor.getType() != null) {
            return switch (sensor.getType().toLowerCase(Locale.ROOT)) {
                case "humidity" -> "%";
                case "co2" -> " ppm";
                case "pressure" -> " hPa";
                default -> "°C";
            };
        }
        return "°C";
    }

    private static String formatVal(double v) {
        return String.format(Locale.US, "%.2f", v);
    }

    private static String trim(String value) {
        return value != null ? value.trim() : "";
    }
}
