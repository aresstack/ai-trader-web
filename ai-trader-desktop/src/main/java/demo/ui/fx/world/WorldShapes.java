package demo.ui.fx.world;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Country outlines of the globe, read once from {@code world/countries.tsv} (Natural Earth 1:50m,
 * public domain; German names). One line per country: ISO alpha-2 code, name, rings. A ring is a
 * closed run of {@code longitude,latitude} pairs; all rings of a country fill by the even-odd
 * rule, so enclaves are holes. A ring that crosses the date line keeps running past 180 degrees
 * instead of jumping back, so no edge spans the whole map.
 */
final class WorldShapes {
    private static final String RESOURCE = "/demo/ui/fx/world/countries.tsv";

    /**
     * @param code  ISO 3166 alpha-2 code; empty for the few areas without one
     * @param rings each ring as {@code lon0, lat0, lon1, lat1, ...}
     */
    record Country(String code, String name, List<double[]> rings, double west, double east, double south, double north) {
        /** Stable key for selection: the code, or the name where there is none. */
        String key() {
            return code.isEmpty() ? name : code;
        }

        /**
         * Where a mark for the whole country sits: the middle of its largest piece, so France is marked in
         * Europe and the United States between the oceans, not halfway to Alaska.
         *
         * @return latitude and longitude
         */
        double[] anchor() {
            double[] best = largest();
            double area = signedArea(best);
            int count = best.length / 2;
            double x = 0, y = 0;
            if (Math.abs(area) < 1e-9) {
                for (int i = 0; i < count; i++) {
                    x += best[2 * i] / count;
                    y += best[2 * i + 1] / count;
                }
            } else {
                for (int i = 0, j = count - 1; i < count; j = i++) {
                    double cross = best[2 * j] * best[2 * i + 1] - best[2 * i] * best[2 * j + 1];
                    x += (best[2 * j] + best[2 * i]) * cross;
                    y += (best[2 * j + 1] + best[2 * i + 1]) * cross;
                }
                x /= 6 * area;
                y /= 6 * area;
            }
            // A ring across the date line runs past 180 degrees; the mark comes back onto the map.
            if (x > 180) x -= 360;
            if (x < -180) x += 360;
            return new double[] {y, x};
        }

        private double[] largest() {
            double[] best = rings.get(0);
            double bestArea = -1;
            for (double[] ring : rings) {
                double area = Math.abs(signedArea(ring));
                if (area > bestArea) {
                    bestArea = area;
                    best = ring;
                }
            }
            return best;
        }

        /** How far the largest piece reaches from the {@link #anchor}, in degrees on the globe. */
        double reach() {
            double[] anchor = anchor();
            double[] middle = GlobeGeometry.direction(anchor[0], anchor[1]);
            double[] ring = largest();
            double farthest = 0;
            for (int i = 0; i < ring.length; i += 2) {
                farthest = Math.max(farthest, GlobeGeometry.angle(middle, GlobeGeometry.direction(ring[i + 1], ring[i])));
            }
            return farthest;
        }

        private static double signedArea(double[] ring) {
            int count = ring.length / 2;
            double sum = 0;
            for (int i = 0, j = count - 1; i < count; j = i++) sum += ring[2 * j] * ring[2 * i + 1] - ring[2 * i] * ring[2 * j + 1];
            return sum / 2;
        }

        boolean contains(double latitude, double longitude) {
            if (latitude < south || latitude > north) return false;
            // Rings that cross the date line continue past 180 degrees, so the same place is tried one turn further.
            return inRings(latitude, longitude) || east > 180 && inRings(latitude, longitude + 360)
                    || west < -180 && inRings(latitude, longitude - 360);
        }

        private boolean inRings(double latitude, double longitude) {
            if (longitude < west || longitude > east) return false;
            boolean inside = false;
            for (double[] ring : rings) {
                int count = ring.length / 2;
                for (int i = 0, j = count - 1; i < count; j = i++) {
                    double xi = ring[2 * i], yi = ring[2 * i + 1];
                    double xj = ring[2 * j], yj = ring[2 * j + 1];
                    if ((yi > latitude) != (yj > latitude)
                            && longitude < (xj - xi) * (latitude - yi) / (yj - yi) + xi) {
                        inside = !inside;
                    }
                }
            }
            return inside;
        }
    }

    private final List<Country> countries;

    private WorldShapes(List<Country> countries) {
        this.countries = List.copyOf(countries);
    }

    /** Read when the first globe is built, and the same for every other one. */
    private static final class Bundled {
        private static final WorldShapes ALL = bundled();
    }

    static WorldShapes load() {
        return Bundled.ALL;
    }

    private static WorldShapes bundled() {
        try (InputStream stream = WorldShapes.class.getResourceAsStream(RESOURCE)) {
            if (stream == null) throw new IllegalStateException("Missing resource " + RESOURCE);
            return read(new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8)));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static WorldShapes read(BufferedReader reader) throws IOException {
        List<Country> result = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isBlank()) continue;
            String[] fields = line.split("\t", -1);
            if (fields.length != 3) throw new IllegalArgumentException("Expected code, name and rings: " + abbreviate(line));
            List<double[]> rings = new ArrayList<>();
            double west = 180, east = -180, south = 90, north = -90;
            for (String text : fields[2].split("\\|")) {
                if (text.isBlank()) continue;
                String[] pairs = text.split(" ");
                double[] ring = new double[pairs.length * 2];
                for (int i = 0; i < pairs.length; i++) {
                    int comma = pairs[i].indexOf(',');
                    double longitude = Double.parseDouble(pairs[i].substring(0, comma));
                    double latitude = Double.parseDouble(pairs[i].substring(comma + 1));
                    ring[2 * i] = longitude;
                    ring[2 * i + 1] = latitude;
                    west = Math.min(west, longitude);
                    east = Math.max(east, longitude);
                    south = Math.min(south, latitude);
                    north = Math.max(north, latitude);
                }
                rings.add(ring);
            }
            if (rings.isEmpty()) continue;
            result.add(new Country(fields[0], fields[1], List.copyOf(rings), west, east, south, north));
        }
        return new WorldShapes(result);
    }

    List<Country> countries() {
        return countries;
    }

    /**
     * The country at a place; small countries win over a larger one drawn around them. Just off a
     * coast the nearest country within about a third of a degree still counts, because the
     * outlines are coarser than a harbour city and a click rarely hits a small island exactly.
     */
    Optional<Country> at(double latitude, double longitude) {
        Optional<Country> exact = exactlyAt(latitude, longitude);
        if (exact.isPresent()) return exact;
        for (double reach : new double[] {0.15, 0.35}) {
            for (int step = 0; step < 8; step++) {
                double angle = Math.PI / 4 * step;
                double nearLatitude = Math.max(-90, Math.min(90, latitude + reach * Math.sin(angle)));
                Optional<Country> near = exactlyAt(nearLatitude, longitude + reach * Math.cos(angle));
                if (near.isPresent()) return near;
            }
        }
        return Optional.empty();
    }

    private Optional<Country> exactlyAt(double latitude, double longitude) {
        Country best = null;
        double bestArea = Double.MAX_VALUE;
        for (Country country : countries) {
            if (!country.contains(latitude, longitude)) continue;
            double area = (country.east() - country.west()) * (country.north() - country.south());
            if (area < bestArea) {
                best = country;
                bestArea = area;
            }
        }
        return Optional.ofNullable(best);
    }

    Optional<Country> byKey(String key) {
        if (key == null) return Optional.empty();
        return countries.stream().filter(country -> country.key().equals(key)).findFirst();
    }

    private static String abbreviate(String line) {
        return line.length() <= 60 ? line : line.substring(0, 60) + "…";
    }
}
