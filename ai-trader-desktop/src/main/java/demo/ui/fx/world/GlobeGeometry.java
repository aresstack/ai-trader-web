package demo.ui.fx.world;

/**
 * The sphere of the globe in JavaFX's axes (x right, y down, z into the screen). Longitude 0 on
 * the equator faces the default camera, north is up and east is to the right, so an unrotated
 * globe reads like a map.
 *
 * <p>Plain arrays without JavaFX types, so the geometry is testable without a toolkit.
 */
final class GlobeGeometry {
    private GlobeGeometry() {
    }

    /** Points, normals, texture coordinates and faces in the layout of {@code VertexFormat.POINT_NORMAL_TEXCOORD}. */
    record Mesh(float[] points, float[] normals, float[] texCoords, int[] faces) {
    }

    /** Unit vector of a place. */
    static double[] direction(double latitude, double longitude) {
        double phi = Math.toRadians(latitude);
        double lambda = Math.toRadians(longitude);
        return new double[] {Math.cos(phi) * Math.sin(lambda), -Math.sin(phi), -Math.cos(phi) * Math.cos(lambda)};
    }

    /** Latitude and longitude of a point on or above the sphere around the origin. */
    static double[] latLon(double x, double y, double z) {
        double length = Math.sqrt(x * x + y * y + z * z);
        if (length == 0) return new double[] {0, 0};
        double latitude = Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, -y / length))));
        double longitude = Math.toDegrees(Math.atan2(x, -z));
        return new double[] {latitude, longitude};
    }

    /** The angle between two unit vectors in degrees: how far two places are apart on the globe. */
    static double angle(double[] one, double[] other) {
        double cosine = one[0] * other[0] + one[1] * other[1] + one[2] * other[2];
        return Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, cosine))));
    }

    /**
     * The shortest way between two places, raised above the ground like the path of a throw.
     *
     * @param from   unit vector of the place it starts at
     * @param to     where it ends; at the very same place the way has no length
     * @param points how many points it is made of, two at least
     * @param top    how high it rises in the middle, in radii of the globe
     * @param aside  how far it leads past the shortest way in the middle, on its northern side; negative for the southern.
     *               Seen from above, two ways between the same places lie beside each other by it
     * @return the points as {x, y, z} in radii of the globe
     */
    static double[][] arc(double[] from, double[] to, int points, double top, double aside) {
        double whole = Math.toRadians(angle(from, to));
        double[] side = cross(from, to);
        // Opposite each other, every way is the shortest; then the one that leads over the north is taken.
        if (length(side) < 1e-6) side = cross(from, Math.abs(from[1]) > 0.99 ? new double[] {1, 0, 0} : new double[] {0, -1, 0});
        side = unit(side);
        double[] ahead = cross(side, from);
        // North is up, and y points down.
        double past = side[1] > 0 ? -aside : aside;
        double[][] way = new double[points][];
        for (int point = 0; point < points; point++) {
            double part = (double) point / (points - 1);
            double turned = whole * part, bow = Math.sin(Math.PI * part);
            double[] on = new double[3];
            for (int axis = 0; axis < 3; axis++) on[axis] = from[axis] * Math.cos(turned) + ahead[axis] * Math.sin(turned) + side[axis] * past * bow;
            way[point] = unit(on);
            for (int axis = 0; axis < 3; axis++) way[point][axis] *= 1 + top * bow;
        }
        return way;
    }

    /**
     * From where several places are seen best: the place the farthest of them is nearest to, but never farther to the
     * south or to the north than said.
     *
     * @param places unit vectors, at least one
     * @return latitude and longitude, and how many degrees away the farthest place is
     */
    static double[] overlook(java.util.List<double[]> places, double south, double north) {
        double[] best = {0, 0, Double.MAX_VALUE};
        for (double latitude = south; latitude <= north; latitude += 5) {
            for (double longitude = -180; longitude < 180; longitude += 5) best = better(places, latitude, longitude, best);
        }
        for (double step = 2.5; step > 0.05; step /= 2) {
            double[] middle = best;
            for (int up = -1; up <= 1; up++) {
                for (int right = -1; right <= 1; right++) {
                    best = better(places, Math.max(south, Math.min(north, middle[0] + up * step)), middle[1] + right * step, best);
                }
            }
        }
        return best;
    }

    private static double[] better(java.util.List<double[]> places, double latitude, double longitude, double[] best) {
        double[] here = direction(latitude, longitude);
        double farthest = 0;
        for (double[] place : places) farthest = Math.max(farthest, angle(here, place));
        return farthest < best[2] ? new double[] {latitude, longitude, farthest} : best;
    }

    private static double[] unit(double[] vector) {
        double length = length(vector);
        return new double[] {vector[0] / length, vector[1] / length, vector[2] / length};
    }

    private static double length(double[] vector) {
        return Math.sqrt(vector[0] * vector[0] + vector[1] * vector[1] + vector[2] * vector[2]);
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[] {a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    /**
     * Whether the globe stands between the camera and a point on or above it.
     *
     * @param point    seen with the globe's middle at the origin and the camera in front of it on the z axis
     * @param distance of the camera from the middle, in the same unit as the radius
     */
    static boolean hidden(double[] point, double radius, double distance) {
        // The line of sight from the camera at (0, 0, -distance) meets the globe before it reaches the point.
        double ahead = point[2] + distance;
        double a = point[0] * point[0] + point[1] * point[1] + ahead * ahead;
        double half = -distance * ahead;
        double root = half * half - a * (distance * distance - radius * radius);
        if (root <= 0) return false;
        double met = (-half - Math.sqrt(root)) / a;
        // A point on the ground is where the line ends, and not behind it.
        return met > 0 && met < 1 - 1e-4;
    }

    /**
     * How far from the middle of the globe the camera has to stand so that everything within {@code angle} degrees of
     * the place it looks at fills this part of the smaller side of the view.
     */
    static double distanceFor(double angle, double radius, double fieldOfView, double part) {
        double seen = Math.toRadians(Math.min(80, angle));
        return radius * (Math.cos(seen) + Math.sin(seen) / (part * Math.tan(Math.toRadians(fieldOfView) / 2)));
    }

    /**
     * Pixels per unit at distance one for a camera whose field of view spans the smaller side of the view. The
     * globe is fitted to the smaller side, so a narrow or a flat window shows it whole instead of cutting it off.
     */
    static double scale(double width, double height, double fieldOfView) {
        return Math.min(width, height) / 2 / Math.tan(Math.toRadians(fieldOfView) / 2);
    }

    /** Radius in pixels of the globe's outline as the camera sees it from the given distance to the centre. */
    static double rim(double scale, double radius, double distance) {
        return scale * radius / Math.sqrt(distance * distance - radius * radius);
    }

    /**
     * Degrees the globe turns per pixel of pointer travel, so that the land under the pointer follows the hand:
     * as many degrees as one pixel covers on the surface facing the camera.
     */
    static double degreesPerPixel(double scale, double radius, double distance) {
        return Math.toDegrees((distance - radius) / (radius * Math.max(1, scale)));
    }

    /**
     * Where the name of a place goes: beside its marker at (x, y), on the first side where it lies inside the
     * view and covers nothing in {@code taken} (the panels over the globe and the names already placed).
     * Each rectangle is {minX, minY, width, height}; null when the name fits nowhere and is left out.
     */
    static double[] labelPlace(double x, double y, double labelWidth, double labelHeight, double viewWidth,
            double viewHeight, java.util.List<double[]> taken) {
        double[][] candidates = {
                {x + 8, y - labelHeight - 2}, {x - 8 - labelWidth, y - labelHeight - 2},
                {x + 8, y + 2}, {x - 8 - labelWidth, y + 2}};
        for (double[] corner : candidates) {
            double[] place = {corner[0], corner[1], labelWidth, labelHeight};
            if (place[0] < 0 || place[1] < 0 || place[0] + labelWidth > viewWidth || place[1] + labelHeight > viewHeight) continue;
            if (taken.stream().noneMatch(other -> overlap(other, place))) return place;
        }
        return null;
    }

    private static boolean overlap(double[] a, double[] b) {
        return a[0] < b[0] + b[2] && b[0] < a[0] + a[2] && a[1] < b[1] + b[3] && b[1] < a[1] + a[3];
    }

    /**
     * A latitude-longitude sphere whose texture is an equirectangular map: u runs from 180° west
     * to 180° east, v from the north pole to the south pole. The seam at the date line has its
     * own column of vertices so the texture does not wrap backwards.
     */
    static Mesh sphere(double radius, int latitudeBands, int longitudeBands) {
        if (latitudeBands < 2 || longitudeBands < 3) throw new IllegalArgumentException("too few bands");
        int columns = longitudeBands + 1;
        int vertices = (latitudeBands + 1) * columns;
        float[] points = new float[vertices * 3];
        float[] normals = new float[vertices * 3];
        float[] texCoords = new float[vertices * 2];
        for (int row = 0; row <= latitudeBands; row++) {
            double latitude = 90 - 180.0 * row / latitudeBands;
            for (int column = 0; column < columns; column++) {
                double longitude = -180 + 360.0 * column / longitudeBands;
                double[] unit = direction(latitude, longitude);
                int vertex = row * columns + column;
                for (int axis = 0; axis < 3; axis++) {
                    points[vertex * 3 + axis] = (float) (unit[axis] * radius);
                    normals[vertex * 3 + axis] = (float) unit[axis];
                }
                texCoords[vertex * 2] = (float) column / longitudeBands;
                texCoords[vertex * 2 + 1] = (float) row / latitudeBands;
            }
        }
        // Two triangles per cell, counter-clockwise seen from outside; three indices (point, normal, texture) per corner.
        int[] faces = new int[latitudeBands * longitudeBands * 2 * 9];
        int next = 0;
        for (int row = 0; row < latitudeBands; row++) {
            for (int column = 0; column < longitudeBands; column++) {
                int topLeft = row * columns + column;
                int bottomLeft = topLeft + columns;
                int bottomRight = bottomLeft + 1;
                int topRight = topLeft + 1;
                next = corner(faces, next, topLeft);
                next = corner(faces, next, bottomLeft);
                next = corner(faces, next, bottomRight);
                next = corner(faces, next, topLeft);
                next = corner(faces, next, bottomRight);
                next = corner(faces, next, topRight);
            }
        }
        return new Mesh(points, normals, texCoords, faces);
    }

    private static int corner(int[] faces, int next, int vertex) {
        faces[next] = vertex;
        faces[next + 1] = vertex;
        faces[next + 2] = vertex;
        return next + 3;
    }
}
