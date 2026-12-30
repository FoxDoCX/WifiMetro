package pw.thedrhax.util;

final class WifiChoice {
    private WifiChoice() {}

    static int rank(boolean wifi, boolean physical, boolean portal, boolean internet) {
        if (!wifi || !physical) return 0;
        return portal ? 3 : internet ? 2 : 1;
    }
}
