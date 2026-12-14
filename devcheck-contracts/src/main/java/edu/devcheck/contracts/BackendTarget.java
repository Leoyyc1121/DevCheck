package edu.devcheck.contracts;

import java.net.URI;
import java.util.Locale;

/** Shared by desktop and one-click startup. Never resolve arbitrary user-entered hostnames. */
public record BackendTarget(URI origin, boolean external) {
    public static final String ENV = "DEV_CHECK_BACKEND_URL";
    public static final String DEFAULT = "http://127.0.0.1:8080";
    public static final int FIXTURE_PORT = 18080;

    public BackendTarget {
        if (!"http".equals(origin.getScheme()) || origin.getPort() <= 0 || origin.getPort() > 65535
                || origin.getPort() == FIXTURE_PORT
                || !("127.0.0.1".equals(origin.getHost()) || "[::1]".equals(origin.getHost()))
                || !origin.toString().equals("http://" + origin.getHost() + ":" + origin.getPort())
                || (!external && !DEFAULT.equals(origin.toString()))) {
            throw invalid();
        }
    }

    public static BackendTarget resolve(String selection, String configured) {
        String input = selection == null || selection.isBlank() ? configured : selection;
        if (input == null || input.isBlank()) return new BackendTarget(URI.create(DEFAULT), false);
        String address = input.strip().toLowerCase(Locale.ROOT);
        if (!address.matches("http://(localhost|127[.]0[.]0[.]1|\\[::1\\]):[1-9][0-9]{0,4}(/api)?/?"))
            throw invalid();
        URI parsed = URI.create(address.replace("localhost", "127.0.0.1"));
        return new BackendTarget(URI.create("http://" + parsed.getRawAuthority()), true);
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("请输入环回地址，例如 http://127.0.0.1:18081。18080 仅用于固定样例");
    }
}
