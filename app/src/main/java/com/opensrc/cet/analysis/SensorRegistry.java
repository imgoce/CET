package com.opensrc.cet.analysis;

import java.util.Locale;
import java.util.OptionalInt;

public final class SensorRegistry {
    private static final int[] COURSE_SENSOR_NUMBERS = {7, 15, 31, 32, 33};

    private SensorRegistry() {
    }

    public static OptionalInt fromBleName(String name) {
        for (int i = 0; i < COURSE_SENSOR_NUMBERS.length; i++) {
            if (("opensrc" + (i + 1)).equals(name)) {
                return OptionalInt.of(COURSE_SENSOR_NUMBERS[i]);
            }
        }
        // 실제 센서는 "sensor 1"처럼 0 없이 광고하기도 한다 (현장 확인). "sensor 01"·"sensor 1" 모두 받는다.
        if (name == null || (name.length() != 8 && name.length() != 9) || !name.startsWith("sensor ")) {
            return OptionalInt.empty();
        }
        int sensorNo = 0;
        for (int i = 7; i < name.length(); i++) {
            char digit = name.charAt(i);
            if (digit < '0' || digit > '9') {
                return OptionalInt.empty();
            }
            sensorNo = sensorNo * 10 + (digit - '0');
        }
        return isRegistered(sensorNo) && !isCourseSensor(sensorNo)
                ? OptionalInt.of(sensorNo) : OptionalInt.empty();
    }

    public static boolean isRegistered(int sensorNo) {
        return sensorNo >= 1 && sensorNo <= 34;
    }

    public static boolean isCourseSensor(int sensorNo) {
        for (int number : COURSE_SENSOR_NUMBERS) {
            if (number == sensorNo) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasUnavailableTemperatureAndHumidity(int sensorNo) {
        return sensorNo == 31 || sensorNo == 32;
    }

    public static String toPublicName(int sensorNo) {
        if (!isRegistered(sensorNo)) {
            throw new IllegalArgumentException("Unregistered sensor number: " + sensorNo);
        }
        return String.format(Locale.ROOT, "sensor %02d", sensorNo);
    }
}
