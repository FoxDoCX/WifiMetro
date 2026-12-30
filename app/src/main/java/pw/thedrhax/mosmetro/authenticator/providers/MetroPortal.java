package pw.thedrhax.mosmetro.authenticator.providers;

import java.util.regex.Pattern;

/** Only known landing pages, never arbitrary subpaths of the operator domain. */
public final class MetroPortal {
    private static final Pattern BUILTIN = Pattern.compile(
            "^(?i:https?://auth\\.wi-fi\\.ru)(?:/(?:auth|new|metro|spb(?:/new)?)/?|/?)"
                    + "(?:\\?[^#\\s\\\\]*)?(?:#[^\\s\\\\]*)?\\z");

    private static volatile MetroPortal current = new MetroPortal(java.util.Collections.emptyMap());
    private final java.util.Map<String,String> aliases;
    final Pattern page;

    public MetroPortal(java.util.Map<String,String> paths) {
        aliases = new java.util.HashMap<>(paths);
        StringBuilder regex = new StringBuilder(BUILTIN.pattern());
        for (String path : aliases.keySet()) {
            regex.append("|^(?i:https?://auth\\.wi-fi\\.ru)").append(Pattern.quote(path))
                    .append("/?(?:\\?[^#\\s\\\\]*)?(?:#[^\\s\\\\]*)?\\z");
        }
        page = Pattern.compile(regex.toString());
    }

    public static MetroPortal active() { return current; }
    public static void activate(MetroPortal table) { current = table; }

    public static String group(String path) {
        return path.startsWith("/spb") ? "spb" : path.startsWith("/auth") ? "legacy" : "msk";
    }

    public String canonical(String path) {
        String key = path.endsWith("/") ? path.substring(0,path.length()-1) : path;
        String city = aliases.get(key);
        return city == null ? path : city.equals("spb") ? "/spb" : "/metro";
    }

    public static boolean host(String url, String expected) {
        try {
            java.net.URI uri = java.net.URI.create(url);
            return ("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                    && expected.equalsIgnoreCase(uri.getRawAuthority()) && uri.getHost()!=null;
        } catch (IllegalArgumentException | NullPointerException ex) { return false; }
    }

    public static boolean accepts(String redirect) {
        return redirect != null && current.page.matcher(redirect).matches();
    }
}
