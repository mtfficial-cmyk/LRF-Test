package com.example.ptfg_lrf;

public class CoordinateCalculator {

    private static final double EARTH_RADIUS = 6378137.0; // WGS84 Ellipsoid semi-major axis

    /**
     * Calculates the target coordinates based on user position, heading, pitch, and distance.
     * 
     * @param userLat  User Latitude in degrees
     * @param userLon  User Longitude in degrees
     * @param distance Horizontal distance to target in meters
     * @param bearing  True bearing in degrees (0-360)
     * @return double[] {targetLat, targetLon}
     */
    public static double[] calculateTargetCoordinates(double userLat, double userLon, double distance, double bearing) {
        double lat1 = Math.toRadians(userLat);
        double lon1 = Math.toRadians(userLon);
        double brng = Math.toRadians(bearing);
        double d = distance;

        double lat2 = Math.asin(Math.sin(lat1) * Math.cos(d / EARTH_RADIUS) +
                Math.cos(lat1) * Math.sin(d / EARTH_RADIUS) * Math.cos(brng));

        double lon2 = lon1 + Math.atan2(Math.sin(brng) * Math.sin(d / EARTH_RADIUS) * Math.cos(lat1),
                Math.cos(d / EARTH_RADIUS) - Math.sin(lat1) * Math.sin(lat2));

        return new double[]{Math.toDegrees(lat2), Math.toDegrees(lon2)};
    }

    /**
     * Calculates horizontal distance if pitch is known.
     * 
     * @param slantDistance Distance measured by laser in meters
     * @param pitchDegrees  Pitch angle in degrees (positive for up, negative for down)
     * @return Horizontal distance in meters
     */
    public static double getHorizontalDistance(double slantDistance, double pitchDegrees) {
        return slantDistance * Math.cos(Math.toRadians(pitchDegrees));
    }
}
