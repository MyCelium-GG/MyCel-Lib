package my.celium.org.internal;

import java.net.URI;

import net.minecraft.network.chat.ClickEvent;

/**
 * Internal: web addresses in chat. Minecraft only encodes {@code http(s)} links and drops the
 * connection of a player who is sent any other, so everything goes through this check.
 */
public final class Links {
    private Links() {
    }

    /** {@code url} as a web address, or {@code null} when it is not one. */
    public static URI web(String url) {
        if (url == null || url.length() > 2048) {
            return null;
        }
        try {
            URI uri = URI.create(url.trim());
            String scheme = uri.getScheme();
            boolean web = "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
            return web && uri.getHost() != null ? uri : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** A click that opens {@code url}, or {@code null} when it is not a web address. */
    public static ClickEvent open(String url) {
        URI uri = web(url);
        return uri == null ? null : new ClickEvent.OpenUrl(uri);
    }
}
