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
