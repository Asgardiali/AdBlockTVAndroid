package tr.reklamsiz.tube;

import android.net.Uri;

/**
 * Ağ katmanı filtresi: reklam sunucularına ve YouTube'un reklam takip uçlarına
 * giden istekleri engeller. Güncelleme gerektiğinde yalnızca bu listeleri düzenlemek yeterli.
 */
final class AdFilter {

    private AdFilter() {}

    /** Bu alan adlarının (ve alt alan adlarının) tamamı engellenir. */
    private static final String[] BLOCKED_HOST_SUFFIXES = {
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "adservice.google.com",
            "2mdn.net",
            "moatads.com"
    };

    /** youtube.com üzerinde bu yol önekleri engellenir. */
    private static final String[] BLOCKED_YT_PATH_PREFIXES = {
            "/pagead/",
            "/api/stats/ads",
            "/ptracking",
            "/get_midroll_info",
            "/get_midroll_"
    };

    static boolean shouldBlock(Uri uri) {
        String host = uri.getHost();
        if (host == null) {
            return false;
        }
        host = host.toLowerCase();

        for (String suffix : BLOCKED_HOST_SUFFIXES) {
            if (host.equals(suffix) || host.endsWith("." + suffix)) {
                return true;
            }
        }

        if (host.equals("youtube.com") || host.endsWith(".youtube.com")) {
            String path = uri.getPath();
            if (path != null) {
                for (String prefix : BLOCKED_YT_PATH_PREFIXES) {
                    if (path.startsWith(prefix)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Betiği enjekte edeceğimiz ana sayfa mı? (youtube.com/tv ...) */
    static boolean isYouTubeTvPage(Uri uri) {
        String host = uri.getHost();
        String path = uri.getPath();
        if (host == null || path == null) {
            return false;
        }
        host = host.toLowerCase();
        return (host.equals("youtube.com") || host.endsWith(".youtube.com"))
                && (path.equals("/tv") || path.startsWith("/tv/"));
    }
}
