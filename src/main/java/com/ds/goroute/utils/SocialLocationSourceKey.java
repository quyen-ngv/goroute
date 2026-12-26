package com.ds.goroute.utils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SocialLocationSourceKey {

    private static final Pattern TIKTOK_POST = Pattern.compile("/(?:video|photo)/(\\d+)(?:/|$)");
    private static final Pattern INSTAGRAM_POST = Pattern.compile("/(?:p|reel|reels|tv)/([A-Za-z0-9_-]+)(?:/|$)");
    private static final Duration SHORT_LINK_TIMEOUT = Duration.ofSeconds(3);
    private static final HttpClient SHORT_LINK_CLIENT = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(SHORT_LINK_TIMEOUT)
            .build();

    private SocialLocationSourceKey() {
    }

    /**
     * One key per post, whichever link to it was shared: {@code tiktok:video:<id>} or
     * {@code instagram:<shortcode>}. A TikTok short link (vt.tiktok.com, vm.tiktok.com,
     * tiktok.com/t/…) carries no id, so {@code shortLinkTarget} is asked where it leads. A link
     * whose post cannot be told keeps the {@link #fromUrl} key, as rows written before this did.
     */
    public static String canonical(String sourceUrl, UnaryOperator<String> shortLinkTarget) {
        String legacy = fromUrl(sourceUrl);
        URI uri = URI.create(sourceUrl.trim());
        String host = canonicalHost(uri.getHost());
        String path = uri.getRawPath() == null ? "" : uri.getRawPath();
        if (isTikTok(host)) {
            if (host.equals("vt.tiktok.com") || host.equals("vm.tiktok.com") || path.startsWith("/t/")) {
                path = tiktokPath(shortLinkTarget.apply(sourceUrl.trim()));
            }
            Matcher post = TIKTOK_POST.matcher(path);
            return post.find() ? "tiktok:video:" + post.group(1) : legacy;
        }
        if (host.equals("instagram.com")) {
            Matcher post = INSTAGRAM_POST.matcher(path);
            return post.find() ? "instagram:" + post.group(1) : legacy;
        }
        return legacy;
    }

    /**
     * Where a TikTok short link redirects to, or null when TikTok does not say within three
     * seconds. Only the Location header is read; the target is never fetched.
     */
    public static String followShortLink(String shortUrl) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(shortUrl))
                    .timeout(SHORT_LINK_TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0")
                    .GET()
                    .build();
            return SHORT_LINK_CLIENT.send(request, HttpResponse.BodyHandlers.discarding())
                    .headers().firstValue("Location").orElse(null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isTikTok(String host) {
        return host.equals("tiktok.com") || host.endsWith(".tiktok.com");
    }

    /** The path of a redirect target on TikTok; empty when it is missing or leads elsewhere. */
    private static String tiktokPath(String target) {
        try {
            URI uri = URI.create(target.trim());
            return uri.getHost() != null && isTikTok(canonicalHost(uri.getHost())) && uri.getRawPath() != null
                    ? uri.getRawPath() : "";
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Share URLs carry tracking parameters that do not identify different
     * videos. Preserve the path (where TikTok/Instagram store the media id)
     * and discard query/fragment values.
     */
    public static String fromUrl(String sourceUrl) {
        try {
            URI uri = URI.create(sourceUrl.trim());
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                throw new IllegalArgumentException("URL must include a host");
            }
            host = canonicalHost(host);
            String path = uri.getRawPath() == null ? "/" : uri.getRawPath();
            path = path.replaceAll("/+", "/");
            if (path.length() > 1 && path.endsWith("/")) {
                path = path.substring(0, path.length() - 1);
            }
            return host + path;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid social URL");
        }
    }

    private static String canonicalHost(String host) {
        String value = host.toLowerCase(Locale.ROOT);
        if (value.startsWith("www.")) {
            value = value.substring(4);
        }
        if (value.equals("instagr.am")) {
            return "instagram.com";
        }
        return value;
    }
}
