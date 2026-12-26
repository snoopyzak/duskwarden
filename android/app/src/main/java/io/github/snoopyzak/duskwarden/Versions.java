package io.github.snoopyzak.duskwarden;

/** Compares version names such as 1.10.0 and 1.9.2 by number. */
final class Versions {
    static boolean newer(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = part(x, i), q = part(y, i);
            if (p != q) return p > q;
        }
        return false;
    }

    private static int part(String[] v, int i) {
        try { return i < v.length ? Integer.parseInt(v[i]) : 0; } catch (NumberFormatException e) { return 0; }
    }
}
