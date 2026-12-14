package vai.berlioz.client.music.loader;

import java.util.List;
import java.util.UUID;

/**
 * Immutable client-side copy of an ambient zone: an axis-aligned block box with a playlist of URLs
 * and optional per-URL aliases.
 * <p>Corners are inclusive block coordinates and may be given in any order; each axis spans
 * {@code min(a1, a2)} to {@code max(a1, a2) + 1} in world space.
 */
public final class AmbientZoneData {
    private final UUID id;
    private final String name;
    // First corner (block coordinates, inclusive)
    private final int x1;
    private final int y1;
    private final int z1;
    // Opposite corner (block coordinates, inclusive)
    private final int x2;
    private final int y2;
    private final int z2;
    /** Track URLs in playback order. */
    private final List<String> urls;
    /** Same size as urls; "" means no alias. */
    private final List<String> aliases;

    /** Creates a zone without aliases. */
    public AmbientZoneData(UUID id, String name, int x1, int y1, int z1, int x2, int y2, int z2, List<String> urls) {
        this(id, name, x1, y1, z1, x2, y2, z2, urls, List.of());
    }

    /** Creates a zone with the given aliases; missing or null entries are padded with "" to match {@code urls}. */
    public AmbientZoneData(UUID id, String name, int x1, int y1, int z1, int x2, int y2, int z2, List<String> urls,
                           List<String> aliases) {
        this.id = id;
        this.name = name;
        this.x1 = x1;
        this.y1 = y1;
        this.z1 = z1;
        this.x2 = x2;
        this.y2 = y2;
        this.z2 = z2;
        this.urls = List.copyOf(urls);
        List<String> aligned = new java.util.ArrayList<>(urls.size());
        for (int i = 0; i < urls.size(); i++) {
            aligned.add(i < aliases.size() && aliases.get(i) != null ? aliases.get(i) : "");
        }
        this.aliases = List.copyOf(aligned);
    }

    /** Returns the aliases, always the same size as {@link #urls()}; "" means no alias. */
    public List<String> aliases() {
        return aliases;
    }

    /** Returns a copy of this zone with the given aliases (re-aligned to the URL count). */
    public AmbientZoneData withAliases(List<String> newAliases) {
        return new AmbientZoneData(id, name, x1, y1, z1, x2, y2, z2, urls, newAliases);
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }

    public int x1() {
        return x1;
    }

    public int y1() {
        return y1;
    }

    public int z1() {
        return z1;
    }

    public int x2() {
        return x2;
    }

    public int y2() {
        return y2;
    }

    public int z2() {
        return z2;
    }

    public List<String> urls() {
        return urls;
    }

    /** Returns the X coordinate of the zone box point closest to {@code px}. */
    public double nearestX(double px) {
        return AmbientZoneData.clamp(px, Math.min(x1, x2), Math.max(x1, x2) + 1);
    }

    /** Returns the Y coordinate of the zone box point closest to {@code py}. */
    public double nearestY(double py) {
        return AmbientZoneData.clamp(py, Math.min(y1, y2), Math.max(y1, y2) + 1);
    }

    /** Returns the Z coordinate of the zone box point closest to {@code pz}. */
    public double nearestZ(double pz) {
        return AmbientZoneData.clamp(pz, Math.min(z1, z2), Math.max(z1, z2) + 1);
    }

    /** Returns the distance in blocks from the point to the zone box; 0 when inside. */
    public double edgeDistance(double px, double py, double pz) {
        double dx = nearestX(px) - px;
        double dy = nearestY(py) - py;
        double dz = nearestZ(pz) - pz;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Returns the X coordinate of the box center, in world space. */
    public double centerX() {
        return (Math.min(x1, x2) + Math.max(x1, x2)) / 2.0 + 0.5;
    }

    public double centerY() {
        return (Math.min(y1, y2) + Math.max(y1, y2)) / 2.0 + 0.5;
    }

    public double centerZ() {
        return (Math.min(z1, z2) + Math.max(z1, z2)) / 2.0 + 0.5;
    }
}
