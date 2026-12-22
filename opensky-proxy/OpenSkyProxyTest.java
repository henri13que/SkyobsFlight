import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

final class OpenSkyProxyTest {
    private static final String TOKEN = "0123456789abcdef0123456789abcdef";
    private static final String AUTHORIZATION = "Bearer " + TOKEN;
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-07T05:00:00Z"), ZoneOffset.UTC);
    private static final long NOW = CLOCK.instant().getEpochSecond();
    private static final String STATE = "/v1/state?icao24=abc123";
    private static final String INBOUND = "/v1/inbound?icao24=abc123&airport=LYPG&before=" + (NOW - 4 * 3600 - 1800);

    public static void main(String[] args) throws Exception {
        validatesAndSharesRequests();
        separatesVariFlightAuthorization();
        refreshesTokenAndRejectsStalePositions();
        findsTheLatestMatchingEarlierLeg();
        loadsRouteHistoryWithinProviderLimits();
        honorsAndPersistsTheProviderBackoff();
        System.out.println("6 OpenSky proxy scenarios passed");
    }

    private static void validatesAndSharesRequests() throws Exception {
        AtomicInteger tokenRequests = new AtomicInteger();
        AtomicInteger stateRequests = new AtomicInteger();
        var proxy = proxy((url, bearer, form) -> {
            if (url.equals(OpenSkyProxy.AUTH)) {
                tokenRequests.incrementAndGet();
                check(form.equals("grant_type=client_credentials&client_id=local-id&client_secret=test+secret"));
                return token("access");
            }
            check(url.equals(OpenSkyProxy.API + "/states/all?icao24=abc123&extended=1") && "access".equals(bearer));
            stateRequests.incrementAndGet();
            Thread.sleep(50);
            return state(NOW);
        }, null);

        check(proxy.route("GET", URI.create(STATE), "Bearer wrong").status() == 401);
        check(proxy.route("POST", URI.create(STATE), AUTHORIZATION).status() == 405);
        check(get(proxy, "/v1/state").status() == 400);
        check(get(proxy, STATE + "&icao24=abc123").status() == 400);
        check(get(proxy, STATE + "&lamin=0").status() == 400);
        check(tokenRequests.get() == 0);
        check(get(proxy, "/v1/health").status() == 200);
        try (var pool = Executors.newFixedThreadPool(4)) {
            Callable<OpenSkyProxy.Reply> request = () -> get(proxy, STATE);
            for (var result : pool.invokeAll(List.of(request, request, request, request))) {
                var live = (OpenSkyProxy.State) result.get().body();
                check(live.category()==6 && live.positionSource()==2 && live.spi() && live.squawk().equals("0456"));
                check(live.geometricMeters()==2200 && live.barometricMeters()==2100 && live.verticalRate()==-3.5);
                check(live.sensors().equals(List.of(23L)) && live.originCountry().equals("Country"));
                check(live.observedAt() == NOW && live.icao24().equals("abc123") && live.callsign().equals("THY12"));
            }
        }
        check(stateRequests.get() == 1 && tokenRequests.get() == 1);
    }

    private static void separatesVariFlightAuthorization() throws Exception {
        String variFlightToken = "abcdef0123456789abcdef0123456789";
        var proxy = new OpenSkyProxy(TOKEN, variFlightToken, "local-id", "test secret",
                (url, bearer, form) -> token("access"), CLOCK, null);
        URI health = URI.create("/v1/variflight/health");
        check(proxy.route("GET", health, AUTHORIZATION).status() == 401);
        check(proxy.route("GET", health, "Bearer " + variFlightToken).status() == 503);
        URI search = URI.create("/v1/variflight/search?number=TK1&date=2026-12-08");
        check(proxy.route("GET", search, AUTHORIZATION).status() == 401);
        check(proxy.route("GET", search, "Bearer " + variFlightToken).status() == 503);
        check(proxy.route("GET", URI.create("/v1/health"), "Bearer " + variFlightToken).status() == 401);
        check(proxy.route("GET", URI.create("/v1/health"), AUTHORIZATION).status() == 200);
    }

    private static void refreshesTokenAndRejectsStalePositions() throws Exception {
        AtomicInteger tokenRequests = new AtomicInteger();
        AtomicInteger stateRequests = new AtomicInteger();
        var proxy = proxy((url, bearer, form) -> {
            if (url.equals(OpenSkyProxy.AUTH)) return token("access-" + tokenRequests.incrementAndGet());
            stateRequests.incrementAndGet();
            if (bearer.equals("access-1")) return new OpenSkyProxy.Upstream(401, "", null);
            check(bearer.equals("access-2"));
            return state(NOW - 121);
        }, null);
        check(get(proxy, STATE).status() == 204);
        check(get(proxy, STATE).status() == 204);
        check(stateRequests.get() == 2 && tokenRequests.get() == 2);
    }

    private static void findsTheLatestMatchingEarlierLeg() throws Exception {
        long yesterday = Math.floorDiv(NOW, OpenSkyProxy.DAY) * OpenSkyProxy.DAY - OpenSkyProxy.DAY;
        String interval = "&begin=" + yesterday + "&end=" + (yesterday + OpenSkyProxy.DAY - 1);
        AtomicInteger flightRequests = new AtomicInteger();
        var proxy = proxy((url, bearer, form) -> {
            if (url.equals(OpenSkyProxy.AUTH)) return token("access");
            flightRequests.incrementAndGet();
            if (url.equals(OpenSkyProxy.API + "/flights/arrival?airport=LDSP" + interval))
                return new OpenSkyProxy.Upstream(404, "", null);
            check(url.equals(OpenSkyProxy.API + "/flights/arrival?airport=LYPG" + interval));
            return new OpenSkyProxy.Upstream(200, "[" +
                    leg("abc123", "LTBA", "LYPG", yesterday - 900, yesterday + 4500) + "," +
                    leg("abc123", "LTFM", "LYPG", yesterday - 4200, yesterday + 2100) + "," +
                    leg("abc123", "LTFM", "LYPG", NOW - 10_000, NOW - 2_000) + "," +
                    leg("abc123", "LTFM", "LDZA", NOW - 23_000, NOW - 19_000) + "," +
                    leg("abc124", "LTFM", "LYPG", NOW - 22_000, NOW - 19_000) + "]", null);
        }, null);
        var reply = get(proxy, INBOUND);
        check(reply.status() == 200);
        var inbound = (OpenSkyProxy.Inbound) reply.body();
        check(inbound.lastSeen() == yesterday + 4500 && inbound.from().equals("LTBA") && inbound.to().equals("LYPG"));
        check(get(proxy, INBOUND.replace("LYPG", "LDSP")).status() == 204);
        check(get(proxy, INBOUND.replace("LYPG", "LYPG&all=true")).status() == 400);
        check(get(proxy, INBOUND).status() == 200 && flightRequests.get() == 2);
    }

    private static void loadsRouteHistoryWithinProviderLimits() throws Exception {
        long begin = Math.floorDiv(NOW, 86_400L) * 86_400L - 86_400L;
        long end = Math.floorDiv(NOW, 86_400L) * 86_400L - 1;
        String path = "/v1/history?airport=LYPG&from=LTBA&callsign=THY1085&begin=" + begin + "&end=" + end;
        AtomicInteger flightRequests = new AtomicInteger();
        var proxy = proxy((url, bearer, form) -> {
            if (url.equals(OpenSkyProxy.AUTH)) return token("access");
            check(url.equals(OpenSkyProxy.API + "/flights/arrival?airport=LYPG&begin=" + begin + "&end=" + end));
            flightRequests.incrementAndGet();
            return new OpenSkyProxy.Upstream(200, "[" +
                    leg("abc123", "LTBA", "LYPG", NOW - 28 * 3600, NOW - 27 * 3600).replace("THY12", "THY1085") + "," +
                    leg("abc123", "LTBA", "LYPG", begin - 3600, begin + 1800).replace("THY12", "THY1085") + "," +
                    leg("abc123", "LTFM", "LYPG", NOW - 28 * 3600, NOW - 27 * 3600) + "," +
                    leg("abc123", "LTBA", "LYPG", NOW - 28 * 3600, NOW - 27 * 3600).replace("THY12", "THY9999") + "," +
                    leg("abc124", "LTBA", "LYPG", NOW - 28 * 3600, NOW - 27 * 3600).replace("THY12", "THY7777") + "," +
                    leg("abc123", "LTBA", "LYPG", NOW - 3 * 3600, NOW - 2 * 3600) + "]", null);
        }, null);

        var reply = get(proxy, path);
        check(reply.status() == 200);
        var history = (List<?>) reply.body();
        check(history.size() == 2);
        check(history.stream().allMatch(row -> row.toString().contains("THY1085")));
        check(get(proxy, path + "&extra=true").status() == 400);
        check(get(proxy, path).status() == 200 && flightRequests.get() == 1);
        check(get(proxy, path.replace("callsign=THY1085", "callsign=bad!")).status() == 400);
        check(get(proxy, path.replace("end=" + end, "end=" + (begin + 2 * OpenSkyProxy.DAY))).status() == 400);

        var emptyProxy = proxy((url, bearer, form) -> {
            if (url.equals(OpenSkyProxy.AUTH)) return token("access");
            check(url.equals(OpenSkyProxy.API + "/flights/arrival?airport=LYPG&begin=" + begin + "&end=" + end));
            return new OpenSkyProxy.Upstream(404, "", null);
        }, null);
        AtomicInteger attempts = new AtomicInteger();
        var damagedThenHealthy = proxy((url, bearer, form) -> {
            if (url.equals(OpenSkyProxy.AUTH)) return token("access");
            String body = attempts.incrementAndGet() == 1 ? "{\"error\":\"temporary\"}" : "[]";
            return new OpenSkyProxy.Upstream(200, body, null);
        }, null);
        check(get(damagedThenHealthy, path).status() == 503);
        check(get(damagedThenHealthy, path).status() == 200);

        var empty = get(emptyProxy, path);
        check(empty.status() == 200 && ((List<?>) empty.body()).isEmpty());
    }

    private static void honorsAndPersistsTheProviderBackoff() throws Exception {
        Path temporary = Files.createTempDirectory("opensky-proxy-test");
        Path limits = temporary.resolve("limits.properties");
        AtomicInteger stateRequests = new AtomicInteger();
        try {
            OpenSkyProxy.Transport transport = (url, bearer, form) -> {
                if (url.equals(OpenSkyProxy.AUTH)) return token("access");
                if (url.contains("/states/")) {
                    stateRequests.incrementAndGet();
                    return new OpenSkyProxy.Upstream(429, "", "600");
                }
                return new OpenSkyProxy.Upstream(404, "", null);
            };
            var first = proxy(transport, limits);
            check(get(first, STATE).retryAfter() == 600);
            var restarted = proxy(transport, limits);
            check(get(restarted, "/v1/state?icao24=abc124").status() == 429);
            check(get(restarted, INBOUND).status() == 204);
            check(stateRequests.get() == 1);
        } finally {
            Files.deleteIfExists(limits);
            Files.deleteIfExists(temporary.resolve("limits.properties.tmp"));
            Files.deleteIfExists(temporary);
        }
    }

    private static OpenSkyProxy proxy(OpenSkyProxy.Transport transport, Path file) throws Exception {
        return new OpenSkyProxy(TOKEN, "local-id", "test secret", transport, CLOCK, file);
    }

    private static OpenSkyProxy.Reply get(OpenSkyProxy proxy, String path) {
        return proxy.route("GET", URI.create(path), AUTHORIZATION);
    }

    private static OpenSkyProxy.Upstream token(String value) {
        return new OpenSkyProxy.Upstream(200, "{\"access_token\":\"" + value + "\",\"expires_in\":1800}", null);
    }

    private static OpenSkyProxy.Upstream state(long at) {
        return new OpenSkyProxy.Upstream(200,
                "{\"states\":[[\"abc123\",\"THY12   \",\"Country\"," + at + "," + NOW +
                        ",19.25,42.4,2100,false,90.0,40.0,-3.5,[23],2200,\"0456\",true,2,6]]}", null);
    }

    private static String leg(String hex, String from, String to, long firstSeen, long lastSeen) {
        return "{\"icao24\":\"" + hex + "\",\"callsign\":\"THY12\",\"estDepartureAirport\":\"" + from +
                "\",\"estArrivalAirport\":\"" + to + "\",\"firstSeen\":" + firstSeen + ",\"lastSeen\":" + lastSeen + "}";
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
