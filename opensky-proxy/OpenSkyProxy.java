import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.Executors;

final class OpenSkyProxy {
    BoardCache boards;
    static final String AUTH = "https://auth.opensky-network.org/auth/realms/opensky-network/protocol/openid-connect/token";
    static final String API = "https://opensky-network.org/api";
    static final long DAY = 86_400;
    private static final Gson JSON = new Gson();

    record Reply(int status, Object body, long retryAfter) {}
    record Upstream(int status, String body, String retryAfter) {}
    interface Transport {
        Upstream send(String url, String bearer, String form) throws IOException, InterruptedException;
    }
    record State(String icao24, String callsign, long observedAt, double latitude, double longitude,
                 Double altitudeMeters, Double speedMetersPerSecond, Double headingDegrees, Boolean onGround,
                 String originCountry, Long lastContact, Double barometricMeters, Double geometricMeters,
                 Double verticalRate, String squawk, Boolean spi, Long positionSource, Long category,
                 List<Long> sensors, Long snapshotAt) {}
    record Inbound(String icao24, String callsign, String from, String to, long firstSeen, long lastSeen, Map<String, Long> estimates) {}
    record HistoryFlight(String icao24, String callsign, String from, String to, long firstSeen, long lastSeen, Map<String, Long> estimates) {}
    private record CacheEntry(JsonElement data, long expiresAt) {}
    private enum Bucket { STATES, FLIGHTS }
    private static final class Unavailable extends Exception {
        final long retryAfter;
        Unavailable(long retryAfter) { this.retryAfter = retryAfter; }
    }

    private final byte[] authorization;
    private final byte[] variFlightAuthorization;
    private final String tokenForm;
    private final Transport transport;
    private VariFlight variFlight;
    private HttpClient oagClient;
    private String oagKey;
    private final Clock clock;
    private final Limits limits;
    private final LinkedHashMap<String, CacheEntry> cache = new LinkedHashMap<>(128, 0.75f, true);
    private final Object[] queryLocks = new Object[32];
    private String token;
    private long tokenExpiresAt;
    private long tokenRetryAt;
    private long tokenRateLimitUntil;

    OpenSkyProxy(String proxyToken, String clientId, String clientSecret, Transport transport, Clock clock, Path limitsPath)
            throws IOException {
        this(proxyToken, proxyToken, clientId, clientSecret, transport, clock, limitsPath);
    }

    OpenSkyProxy(String proxyToken, String variFlightToken, String clientId, String clientSecret,
                 Transport transport, Clock clock, Path limitsPath) throws IOException {
        if (!proxyToken.matches("[A-Za-z0-9._~-]{32,128}") ||
                !variFlightToken.matches("[A-Za-z0-9._~-]{32,128}") || clientId.isBlank() || clientSecret.isBlank()) {
            throw new IllegalArgumentException("Set valid proxy and OpenSky credentials");
        }
        this.authorization = ("Bearer " + proxyToken).getBytes(StandardCharsets.UTF_8);
        this.variFlightAuthorization = ("Bearer " + variFlightToken).getBytes(StandardCharsets.UTF_8);
        this.tokenForm = "grant_type=client_credentials&client_id=" + encode(clientId) + "&client_secret=" + encode(clientSecret);
        this.transport = transport;
        this.clock = clock;
        this.limits = new Limits(limitsPath);
        for (int i = 0; i < queryLocks.length; i++) queryLocks[i] = new Object();
    }

    Reply route(String method, URI uri, String auth) {
        String requestPath = uri.getRawPath();
        boolean variFlightRoute = "/v1/variflight/health".equals(requestPath) || "/v1/variflight/status".equals(requestPath)
                || "/v1/variflight/search".equals(requestPath);
        byte[] expectedAuthorization = variFlightRoute ? variFlightAuthorization : authorization;
        if (auth == null || !MessageDigest.isEqual(expectedAuthorization, auth.getBytes(StandardCharsets.UTF_8))) {
            return new Reply(401, null, 0);
        }
        if (!method.equals("GET")) return new Reply(405, null, 0);
        Map<String, String> params = params(uri.getRawQuery());
        if (params == null || uri.getRawPath() == null) return new Reply(400, null, 0);

        try {
            long now = clock.instant().getEpochSecond();
            String aircraft = params.getOrDefault("icao24", "");
            return switch (uri.getRawPath()) {
                case "/v1/variflight/health", "/v1/variflight/status", "/v1/variflight/search" -> {
                    if (variFlight == null) yield new Reply(503,null,0);
                    try {
                        if (uri.getRawPath().endsWith("/health"))
                            yield params.isEmpty() ? variFlight.health() : new Reply(400,null,0);
                        if (uri.getRawPath().endsWith("/search")) yield variFlight.search(params, now);
                        yield variFlight.lookup(params, now);
                    } catch (java.time.DateTimeException invalid) {
                        yield new Reply(400,null,0);
                    } catch (VariFlight.UpstreamFailure upstream) {
                        if (uri.getRawPath().endsWith("/search"))
                            yield variFlight.searchFailure(params, upstream.category, upstream.providerStatus);
                        yield new Reply(502, Map.of(
                                "error", "VariFlight " + upstream.category,
                                "providerStatus", upstream.providerStatus), 0);
                    } catch (IOException upstream) {
                        if (uri.getRawPath().endsWith("/search"))
                            yield variFlight.searchFailure(params, "transport_error", null);
                        yield new Reply(502, Map.of("error", "VariFlight MCP transport failed"), 0);
                    } catch (RuntimeException malformed) {
                        if (uri.getRawPath().endsWith("/search"))
                            yield variFlight.searchFailure(params, "parse_error", 200);
                        yield new Reply(502, Map.of("error", "VariFlight MCP response could not be parsed"), 0);
                    }
                }
                case "/v1/oag/status" -> oagStatus(params, now);
                case "/v1/board" -> boards == null ? new Reply(503, null, 0) : boards.get(params, now);
                case "/v1/health" -> {
                    if (!params.isEmpty()) yield new Reply(400, null, 0);
                    accessToken(null);
                    yield success(Map.of("status", "ready"));
                }
                case "/v1/state" -> {
                    if (params.size() != 1 || !aircraft.matches("[a-f0-9]{6}")) yield new Reply(400, null, 0);
                    String path = "/states/all?icao24=" + aircraft + "&extended=1";
                    yield success(state(cached(path, Bucket.STATES, 1, 45), aircraft, now));
                }
                case "/v1/inbound" -> {
                    String airport = params.getOrDefault("airport", "");
                    String rawBefore = params.getOrDefault("before", "");
                    if (params.size() != 3 || !aircraft.matches("[a-f0-9]{6}") || !airport.matches("[A-Z]{4}") ||
                            !rawBefore.matches("[0-9]{1,11}")) yield new Reply(400, null, 0);
                    long before = Long.parseLong(rawBefore);
                    if (before < now - 30 * DAY || before > now + DAY) yield success(null);
                    long begin = utcDayStart(before - DAY);
                    long end = Math.min(utcDayStart(before) + DAY, utcDayStart(now)) - 1;
                    if (end < before - DAY) yield success(null);
                    // The arrivals endpoint includes legs whose takeoff preceded the query window.
                    String path = "/flights/arrival?airport=" + airport + "&begin=" + begin + "&end=" + end;
                    yield success(inbound(cached(path, Bucket.FLIGHTS, 30, 900), aircraft, airport, before, end));
                }
                case "/v1/history" -> {
                    String airport = params.getOrDefault("airport", "");
                    String origin = params.getOrDefault("from", "");
                    String flightCallsign = params.getOrDefault("callsign", "");
                    String rawBegin = params.getOrDefault("begin", "");
                    String rawEnd = params.getOrDefault("end", "");
                    if (params.size() != 5 || !airport.matches("[A-Z]{4}") || !origin.matches("[A-Z]{4}") ||
                            origin.equals(airport) || !flightCallsign.matches("[A-Z0-9]{2,8}") ||
                            !rawBegin.matches("[0-9]{1,11}") || !rawEnd.matches("[0-9]{1,11}")) {
                        yield new Reply(400, null, 0);
                    }
                    long begin = Long.parseLong(rawBegin);
                    long end = Long.parseLong(rawEnd);
                    if (begin <= 0 || begin >= end || end - begin >= 2 * DAY ||
                            end >= utcDayStart(now) || begin < utcDayStart(now) - 31 * DAY) {
                        yield new Reply(400, null, 0);
                    }
                    String path = "/flights/arrival?airport=" + airport + "&begin=" + begin + "&end=" + end;
                    yield success(history(cached(path, Bucket.FLIGHTS, 30, 900), origin, airport,
                            flightCallsign, begin, end));
                }
                default -> new Reply(404, null, 0);
            };
        } catch (Unavailable error) {
            return new Reply(error.retryAfter > 0 ? 429 : 503, null, error.retryAfter);
        } catch (IOException error) {
            return new Reply(503, null, 0);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            return new Reply(503, null, 0);
        }
    }

    private Reply oagStatus(Map<String, String> params, long now)
            throws IOException, InterruptedException, Unavailable {
        if (oagKey == null || oagKey.isBlank() || oagClient == null) return new Reply(503, null, 0);

        String carrier = params.getOrDefault("carrier", "");
        String number = params.getOrDefault("number", "");
        String date = params.getOrDefault("date", "");
        String dep = params.getOrDefault("dep", "");
        String arr = params.getOrDefault("arr", "");
        if (params.size() != 5 || !carrier.matches("[A-Z0-9]{2}") ||
                !number.matches("[1-9][0-9]{0,3}") || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") ||
                !dep.matches("[A-Z]{3}") || !arr.matches("[A-Z]{3}") || dep.equals(arr)) {
            return new Reply(400, null, 0);
        }
        try {
            java.time.LocalDate.parse(date);
        } catch (java.time.DateTimeException invalid) {
            return new Reply(400, null, 0);
        }

        limits.reserveOag(now);
        String url = "https://api.oag.com/flight-instances/?version=v2&Content=Status&CodeType=IATA&Limit=10" +
                "&CarrierCode=" + carrier + "&FlightNumber=" + number + "&DepartureDateTime=" + date +
                "&DepartureAirport=" + dep + "&ArrivalAirport=" + arr;
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(12))
                .header("Accept", "application/json").header("Subscription-Key", oagKey).GET().build();
        var response = oagClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() == 429) {
            long wait = retrySeconds(response.headers().firstValue("Retry-After").orElse(null));
            limits.pauseOag(now + wait);
            return new Reply(429, null, wait);
        }
        if (response.statusCode() == 204 || response.statusCode() == 404) return new Reply(204, null, 0);
        if (response.statusCode() != 200) return new Reply(502, null, 0);
        try {
            JsonObject payload = JsonParser.parseString(response.body()).getAsJsonObject();
            if (!payload.has("data") || !payload.get("data").isJsonArray()) return new Reply(502, null, 0);
            JsonElement paging = payload.get("paging");
            boolean incomplete = paging != null && paging.isJsonObject() &&
                    paging.getAsJsonObject().has("next") && !paging.getAsJsonObject().get("next").isJsonNull() &&
                    !paging.getAsJsonObject().get("next").toString().equals("\"\"");
            if (incomplete) return new Reply(422, null, 0);
            return success(Map.of("data", payload.getAsJsonArray("data"), "receivedAt", now * 1000));
        } catch (IllegalStateException | com.google.gson.JsonParseException malformed) {
            return new Reply(502, null, 0);
        }
    }

    private JsonElement cached(String path, Bucket bucket, int credits, int ttl)
            throws IOException, InterruptedException, Unavailable {
        Object lock = queryLocks[Math.floorMod(path.hashCode(), queryLocks.length)];
        synchronized (lock) {
            long now = clock.instant().getEpochSecond();
            synchronized (cache) {
                CacheEntry entry = cache.get(path);
                if (entry != null && entry.expiresAt > now) return entry.data;
            }
            String bearer = accessToken(null);
            Upstream response = query(path, bucket, credits, bearer);
            if (response.status == 401) response = query(path, bucket, credits, accessToken(bearer));

            JsonElement data = switch (response.status) {
                case 200 -> {
                    try {
                        JsonElement payload = JsonParser.parseString(response.body);
                        if (bucket == Bucket.FLIGHTS && !payload.isJsonArray()) throw new Unavailable(0);
                        if (bucket == Bucket.STATES) {
                            JsonElement states = payload.isJsonObject() ? payload.getAsJsonObject().get("states") : null;
                            if (states == null || !(states.isJsonNull() || states.isJsonArray())) throw new Unavailable(0);
                        }
                        yield payload;
                    } catch (RuntimeException malformed) {
                        throw new Unavailable(0);
                    }
                }
                case 204 -> com.google.gson.JsonNull.INSTANCE;
                case 404 -> {
                    if (bucket != Bucket.FLIGHTS) throw new Unavailable(0);
                    yield com.google.gson.JsonNull.INSTANCE;
                }
                default -> throw new Unavailable(0);
            };
            synchronized (cache) {
                cache.put(path, new CacheEntry(data, clock.instant().getEpochSecond() + ttl));
                if (cache.size() > 512) cache.pollFirstEntry();
            }
            return data;
        }
    }

    private Upstream query(String path, Bucket bucket, int credits, String bearer)
            throws IOException, InterruptedException, Unavailable {
        long now = clock.instant().getEpochSecond();
        limits.reserve(bucket, credits, now);
        Upstream response = transport.send(API + path, bearer, null);
        if (response.status == 429) {
            long retry = retrySeconds(response.retryAfter);
            limits.pause(bucket, now + retry);
            throw new Unavailable(retry);
        }
        return response;
    }

    private synchronized String accessToken(String rejectedToken)
            throws IOException, InterruptedException, Unavailable {
        long now = clock.instant().getEpochSecond();
        if (token != null && tokenExpiresAt > now && !token.equals(rejectedToken)) return token;
        if (rejectedToken != null && rejectedToken.equals(token)) token = null;
        if (tokenRateLimitUntil > now) throw new Unavailable(tokenRateLimitUntil - now);
        if (tokenRetryAt > now) throw new Unavailable(0);
        tokenRetryAt = now + 60;
        Upstream response = transport.send(AUTH, null, tokenForm);
        if (response.status == 429) {
            long retry = retrySeconds(response.retryAfter);
            tokenRateLimitUntil = now + retry;
            throw new Unavailable(retry);
        }
        if (response.status != 200) throw new Unavailable(0);
        try {
            JsonObject json = JsonParser.parseString(response.body).getAsJsonObject();
            String value = string(json.get("access_token"));
            Long duration = integer(json.get("expires_in"));
            if (value == null || value.isBlank() || value.chars().anyMatch(c -> c <= 32 || c >= 127)) {
                throw new Unavailable(0);
            }
            token = value;
            long seconds = duration == null ? 1800 : Math.clamp(duration, 1, 3600);
            tokenExpiresAt = now + Math.max(1, seconds - 30);
            tokenRetryAt = 0;
            return value;
        } catch (RuntimeException malformed) {
            throw new Unavailable(0);
        }
    }

    private static Map<String, String> params(String query) {
        Map<String, String> result = new HashMap<>();
        if (query == null) return result;
        if (query.length() > 128) return null;
        for (String pair : query.split("&", -1)) {
            String[] parts = pair.split("=", -1);
            if (parts.length != 2 || result.putIfAbsent(parts[0], parts[1]) != null) return null;
        }
        return result;
    }

    private static State state(JsonElement response, String aircraft, long now) {
        if (!response.isJsonObject()) return null;
        JsonElement states = response.getAsJsonObject().get("states");
        if (states == null || !states.isJsonArray()) return null;
        State match = null;
        for (JsonElement entry : states.getAsJsonArray()) {
            if (!entry.isJsonArray()) continue;
            JsonArray row = entry.getAsJsonArray();
            if (row.size() < 14 || !aircraft.equals(string(row.get(0)))) continue;
            Long time = integer(row.get(3));
            Double lat = number(row.get(6));
            Double lon = number(row.get(5));
            if (time == null || time < now - 120 || time > now || lat == null || Math.abs(lat) > 90 ||
                    lon == null || Math.abs(lon) > 180) continue;
            if (match != null) return null;
            Double altitude = number(row.get(7));
            List<Long> receivers = new ArrayList<>();
            if (row.get(12).isJsonArray()) for (var sensor : row.get(12).getAsJsonArray()) {
                Long id = integer(sensor);
                if (id != null && receivers.size() < 128) receivers.add(id);
            }
            match = new State(aircraft, callsign(row.get(1)), time, lat, lon,
                    altitude != null ? altitude : number(row.get(13)), number(row.get(9)), number(row.get(10)),
                    row.get(8).isJsonPrimitive() && row.get(8).getAsJsonPrimitive().isBoolean() ? row.get(8).getAsBoolean() : null,
                    string(row.get(2)), integer(row.get(4)), altitude, number(row.get(13)),
                    number(row.get(11)), row.size()>14 ? string(row.get(14)) : null,
                    row.size()>15 && row.get(15).isJsonPrimitive() && row.get(15).getAsJsonPrimitive().isBoolean()
                        ? row.get(15).getAsBoolean() : null,
                    row.size()>16 ? integer(row.get(16)) : null, row.size()>17 ? integer(row.get(17)) : null,
                    receivers.isEmpty() ? null : receivers, integer(response.getAsJsonObject().get("time")));
        }
        return match;
    }

    private static Map<String, Long> estimates(JsonObject row) {
        Map<String,Long> result = new LinkedHashMap<>();
        for (String name : List.of("estDepartureAirportHorizDistance", "estDepartureAirportVertDistance",
                "estArrivalAirportHorizDistance", "estArrivalAirportVertDistance",
                "departureAirportCandidatesCount", "arrivalAirportCandidatesCount")) {
            Long value = integer(row.get(name));
            if (value != null) result.put(name,value);
        }
        return result.isEmpty() ? null : result;
    }

    private static Inbound inbound(JsonElement response, String aircraft, String airport, long before, long end) {
        if (!response.isJsonArray()) return null;
        Inbound newest = null;
        boolean ambiguous = false;
        for (JsonElement entry : response.getAsJsonArray()) {
            if (!entry.isJsonObject()) continue;
            JsonObject row = entry.getAsJsonObject();
            if (!aircraft.equals(string(row.get("icao24"))) || !airport.equals(string(row.get("estArrivalAirport")))) continue;
            String from = string(row.get("estDepartureAirport"));
            Long start = integer(row.get("firstSeen"));
            Long last = integer(row.get("lastSeen"));
            if (from == null || !from.matches("[A-Z]{4}") || from.equals(airport) || start == null || last == null ||
                    start <= 0 || start >= last || last >= before || last < before - DAY || last > end) continue;
            var match = new Inbound(aircraft, callsign(row.get("callsign")), from, airport, start, last, estimates(row));
            if (newest == null || match.lastSeen > newest.lastSeen) {
                newest = match;
                ambiguous = false;
            } else if (match.lastSeen == newest.lastSeen && !match.equals(newest)) {
                ambiguous = true;
            }
        }
        return ambiguous ? null : newest;
    }

    private static List<HistoryFlight> history(JsonElement response, String origin, String destination,
                                                String flightCallsign, long begin, long end) {
        if (!response.isJsonArray()) return List.of();
        var matches = new ArrayList<HistoryFlight>();
        for (JsonElement entry : response.getAsJsonArray()) {
            if (!entry.isJsonObject()) continue;
            JsonObject row = entry.getAsJsonObject();
            String aircraft = string(row.get("icao24"));
            String callsign = callsign(row.get("callsign"));
            String from = string(row.get("estDepartureAirport"));
            String to = string(row.get("estArrivalAirport"));
            Long firstSeen = integer(row.get("firstSeen"));
            Long lastSeen = integer(row.get("lastSeen"));
            if (aircraft == null || !aircraft.matches("[a-f0-9]{6}") ||
                    !flightCallsign.equals(callsign) || !origin.equals(from) ||
                    !destination.equals(to) || firstSeen == null || lastSeen == null || firstSeen <= 0 ||
                    firstSeen >= lastSeen || lastSeen < begin || lastSeen > end) continue;
            matches.add(new HistoryFlight(aircraft, callsign, from, to, firstSeen, lastSeen, estimates(row)));
        }
        matches.sort((a, b) -> Long.compare(b.firstSeen, a.firstSeen));
        return List.copyOf(matches);
    }

    private static Double number(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) return null;
        double number = value.getAsDouble();
        return Double.isFinite(number) ? number : null;
    }

    private static Long integer(JsonElement value) {
        Double number = number(value);
        return number != null && number == Math.rint(number) ? number.longValue() : null;
    }

    private static String string(JsonElement value) {
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString() ? value.getAsString() : null;
    }

    private static String callsign(JsonElement field) {
        String value = string(field);
        if (value == null) return null;
        String clean = value.strip().toUpperCase(Locale.ROOT);
        return clean.matches("[A-Z0-9]{2,8}") ? clean : null;
    }

    private static long utcDayStart(long time) { return Math.floorDiv(time, DAY) * DAY; }
    private static String encode(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
    private static Reply success(Object body) { return new Reply(body == null ? 204 : 200, body, 0); }

    private static long retrySeconds(String header) {
        try {
            return Math.clamp(Long.parseLong(header), 1, DAY);
        } catch (NumberFormatException invalid) {
            return 1800;
        }
    }

    /** Separate process-wide credit buckets, with persistent daily expenditure and provider backoff. */
    private static final class Limits {
        private final Path file;
        private final Properties values = new Properties();

        Limits(Path file) throws IOException {
            this.file = file;
            if (file != null && Files.exists(file)) {
                try (var input = Files.newInputStream(file)) {
                    values.load(input);
                }
            }
        }

        synchronized void reserve(Bucket bucket, int credits, long now) throws IOException, Unavailable {
            long until = get(bucket + ".until");
            if (until > now) throw new Unavailable(until - now);
            long day = utcDayStart(now);
            long spent = get(bucket + ".day") == day ? get(bucket + ".spent") : 0;
            if (spent + credits > 4000) throw new Unavailable(day + DAY - now);
            values.setProperty(bucket + ".day", Long.toString(day));
            values.setProperty(bucket + ".spent", Long.toString(spent + credits));
            persist();
        }

        synchronized void reserveOag(long now) throws IOException, Unavailable {
            long paused = get("oag.until");
            if (paused > now) throw new Unavailable(paused - now);
            long window = 30 * DAY;
            var requests = new ArrayList<Long>();
            for (String timestamp : values.getProperty("oag.requests", "").split(",")) {
                if (!timestamp.isEmpty()) {
                    long at = Long.parseLong(timestamp);
                    if (at > now - window) requests.add(at);
                }
            }
            if (requests.size() >= 1000) throw new Unavailable(Math.max(1, requests.getFirst() + window - now));
            requests.add(now);
            String previous = values.getProperty("oag.requests", "");
            values.setProperty("oag.requests", String.join(",", requests.stream().map(String::valueOf).toList()));
            try {
                persist();
            } catch (IOException failure) {
                values.setProperty("oag.requests", previous);
                throw failure;
            }
        }

        synchronized void pauseOag(long until) throws IOException {
            values.setProperty("oag.until", Long.toString(Math.max(get("oag.until"), until)));
            persist();
        }

        synchronized void pause(Bucket bucket, long until) throws IOException {
            values.setProperty(bucket + ".until", Long.toString(Math.max(get(bucket + ".until"), until)));
            persist();
        }

        private long get(String key) { return Long.parseLong(values.getProperty(key, "0")); }

        private void persist() throws IOException {
            if (file == null) return;
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            try (var output = Files.newOutputStream(temporary)) {
                values.store(output, null);
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Upstream fetch(HttpClient client, String url, String bearer, String form)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10));
        if (form != null) {
            request.header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form));
        } else {
            request.header("Authorization", "Bearer " + bearer).GET();
        }
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return new Upstream(response.statusCode(), response.body(), response.headers()
                .firstValue("X-Rate-Limit-Retry-After-Seconds").orElseGet(() -> response.headers().firstValue("Retry-After").orElse(null)));
    }

    private void serve(HttpExchange exchange) throws IOException {
        try (exchange) {
            Reply reply = route(exchange.getRequestMethod(), exchange.getRequestURI(),
                    exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            if (reply.retryAfter > 0) exchange.getResponseHeaders().set("Retry-After", Long.toString(reply.retryAfter));
            if (reply.body == null) {
                exchange.sendResponseHeaders(reply.status, -1);
                return;
            }
            byte[] body = JSON.toJson(reply.body).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.sendResponseHeaders(reply.status, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    public static void main(String[] args) throws IOException {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        String path = System.getenv("OPENSKY_LIMITS_FILE");
        String openSkyProxyToken = required("OPENSKY_PROXY_TOKEN");
        var proxy = new OpenSkyProxy(openSkyProxyToken, optional("VARIFLIGHT_PROXY_TOKEN", openSkyProxyToken),
                required("OPENSKY_CLIENT_ID"), required("OPENSKY_CLIENT_SECRET"),
                (url, bearer, form) -> fetch(client, url, bearer, form), Clock.systemUTC(),
                path == null ? null : Path.of(path));
        proxy.boards = BoardCache.fromEnvironment(client);
        proxy.oagClient = client;
        proxy.oagKey = System.getenv("OAG_FLIGHT_INFO_KEY");
        proxy.variFlight = VariFlight.connect(System.getenv("VARIFLIGHT_API_KEY"), Path.of("/data/variflight"), client);
        var server = HttpServer.create(new InetSocketAddress(8080), 32);
        server.createContext("/", proxy::serve);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.start();
        System.out.println("OpenSky proxy listening on port 8080");
    }

    private static String required(String setting) {
        return Objects.requireNonNull(System.getenv(setting), "Missing " + setting);
    }

    private static String optional(String setting, String fallback) {
        String value = System.getenv(setting);
        return value == null || value.isBlank() ? fallback : value;
    }
}
