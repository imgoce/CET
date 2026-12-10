package com.opensrc.cet.analysis;

import com.opensrc.cet.data.MapMarker;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeMap;
import java.util.function.BiPredicate;
import java.util.function.Function;
import java.util.function.ToIntFunction;

public final class CollectionWindowSelector<T> {
    static final int WINDOW_SECONDS = 10;

    private final ToIntFunction<T> sensorNo;
    private final Function<T, Instant> measuredAt;
    private final Function<T, Instant> collectedAt;
    private final ToIntFunction<T> rssiDbm;

    public CollectionWindowSelector(ToIntFunction<T> sensorNo, Function<T, Instant> measuredAt,
            Function<T, Instant> collectedAt, ToIntFunction<T> rssiDbm) {
        this.sensorNo = sensorNo;
        this.measuredAt = measuredAt;
        this.collectedAt = collectedAt;
        this.rssiDbm = rssiDbm;
    }

    public Optional<Selection<T>> select(Instant windowStartAt, Instant closedAt,
            Iterable<T> measurements, BiPredicate<Integer, Instant> alreadyCredited) {
        return select(windowStartAt, closedAt, measurements, alreadyCredited,
                null, null, Collections.emptyList());
    }

    public Optional<Selection<T>> select(Instant windowStartAt, Instant closedAt,
            Iterable<T> measurements, BiPredicate<Integer, Instant> alreadyCredited,
            Double phoneLatitude, Double phoneLongitude, Iterable<MapMarker> sites) {
        Instant windowEndAt = windowStartAt.plusSeconds(WINDOW_SECONDS);
        if (closedAt.isBefore(windowEndAt)) {
            return Optional.empty();
        }

        TreeMap<Integer, T> lastReceived = new TreeMap<>();
        TreeMap<Integer, T> latest = new TreeMap<>();
        for (T measurement : measurements) {
            Instant received = collectedAt.apply(measurement);
            if (received.isBefore(windowStartAt) || !received.isBefore(windowEndAt)) {
                continue;
            }
            int number = sensorNo.applyAsInt(measurement);
            T previous = lastReceived.get(number);
            if (previous == null || !received.isBefore(collectedAt.apply(previous))) {
                lastReceived.put(number, measurement);
            }
            if (!alreadyCredited.test(number, measuredAt.apply(measurement))) {
                latest.merge(number, measurement, this::preferLatest);
            }
        }

        Map<Integer, Double> distances = new HashMap<>();
        if (validCoordinates(phoneLatitude, phoneLongitude)) {
            for (MapMarker site : sites) {
                if (lastReceived.containsKey(site.sensorNo) && validCoordinates(site.latitude, site.longitude)) {
                    distances.put(site.sensorNo, distanceMeters(phoneLatitude, phoneLongitude,
                            site.latitude, site.longitude));
                }
            }
        }
        T observation = nearest(lastReceived, distances);
        T candidate = nearest(latest, distances);
        return Optional.of(new Selection<>(Collections.unmodifiableList(new ArrayList<>(latest.values())),
                candidate == null ? OptionalInt.empty() : OptionalInt.of(sensorNo.applyAsInt(candidate)),
                observation));
    }

    private static boolean validCoordinates(Double lat, Double lon) {
        return lat != null && lon != null && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
    }

    private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double sinLat = Math.sin(Math.toRadians(lat2 - lat1) / 2);
        double sinLon = Math.sin(Math.toRadians(lon2 - lon1) / 2);
        double a = sinLat * sinLat + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * sinLon * sinLon;
        return 2 * 6_371_000 * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    private T nearest(TreeMap<Integer, T> readings, Map<Integer, Double> distances) {
        T closest = null;
        double shortest = Double.POSITIVE_INFINITY;
        // 같은 거리는 센서 번호순
        for (Map.Entry<Integer, T> entry : readings.entrySet()) {
            Double distance = distances.get(entry.getKey());
            if (distance != null && distance < shortest) {
                shortest = distance;
                closest = entry.getValue();
            }
        }
        return closest;
    }

    private T preferLatest(T previous, T incoming) {
        int order = measuredAt.apply(incoming).compareTo(measuredAt.apply(previous));
        if (order == 0) {
            return rssiDbm.applyAsInt(incoming) > rssiDbm.applyAsInt(previous)
                    ? incoming : previous;
        }
        return order > 0 ? incoming : previous;
    }

    public static final class Selection<T> {
        private final List<T> measurements;
        private final OptionalInt candidateSensorNo;

        private final T petObservation;

        private Selection(List<T> measurements, OptionalInt candidateSensorNo, T petObservation) {
            this.measurements = measurements;
            this.candidateSensorNo = candidateSensorNo;
            this.petObservation = petObservation;
        }

        public Optional<T> petObservation() {
            return Optional.ofNullable(petObservation);
        }

        public List<T> measurements() {
            return measurements;
        }

        public OptionalInt candidateSensorNo() {
            return candidateSensorNo;
        }
    }
}
