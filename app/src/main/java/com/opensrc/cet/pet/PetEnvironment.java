package com.opensrc.cet.pet;

import com.opensrc.cet.analysis.SiteEnvironmentRules;
import com.opensrc.cet.data.Measurement;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class PetEnvironment {
    public enum Action { DEFAULT, SHIVER, SWEAT, COUGH }
    public enum Background { DEFAULT, DESERT, DROPLETS }

    public final Action action;
    public final Background background;

    private PetEnvironment(Action action, Background background) {
        this.action = action;
        this.background = background;
    }

    public static Measurement latestObservation(Measurement previous, Measurement received) {
        if (received == null || (previous != null && !received.collectedAt.isAfter(previous.collectedAt))) {
            return previous;
        }
        return received;
    }

    public static PetEnvironment fromObservation(Measurement reading) {
        if (reading == null) return new PetEnvironment(Action.DEFAULT, Background.DEFAULT);
        SiteEnvironmentRules rules = new SiteEnvironmentRules(reading.sensorNo);
        rules.include(reading.sensorNo, reading.temperatureC, reading.measuredAt,
                reading.humidityRh, reading.measuredAt, reading.eco2Ppm, reading.measuredAt);
        return resolve(rules.temperatureState().name(), rules.humidityState().name());
    }

    public List<Action> actionsForReading(boolean coughEnabled, Integer validEco2Ppm) {
        // 첫 행동은 한 번 재생한 뒤 마지막 온도 행동을 유지
        if (coughEnabled && validEco2Ppm != null && validEco2Ppm >= 1000 && validEco2Ppm <= 5000) {
            return Collections.unmodifiableList(Arrays.asList(Action.COUGH, action));
        }
        return Collections.singletonList(action);
    }

    public PetEnvironment withCough(boolean enabled, Integer eco2, java.time.Instant receivedAt) {
        if (enabled && receivedAt != null && java.time.Instant.now().isBefore(receivedAt.plusSeconds(2))
                && actionsForReading(true, eco2).contains(Action.COUGH)) {
            return new PetEnvironment(Action.COUGH, background);
        }
        return this;
    }

    public static PetEnvironment resolve(String temperatureState, String humidityState) {
        Action action = Action.DEFAULT;
        if ("COLD".equals(temperatureState)) {
            action = Action.SHIVER;
        } else if ("HOT".equals(temperatureState)) {
            action = Action.SWEAT;
        }

        Background background = Background.DEFAULT;
        if ("DRY".equals(humidityState)) {
            background = Background.DESERT;
        } else if ("HUMID".equals(humidityState)) {
            background = Background.DROPLETS;
        }
        return new PetEnvironment(action, background);
    }
}
