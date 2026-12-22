import com.google.gson.JsonParser;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;

final class BoardCache {
    interface Load { OpenSkyProxy.Upstream fetch(String iata) throws IOException, InterruptedException; }
    private record Entry(long expires, OpenSkyProxy.Reply reply) {}
    private final Map<String, Entry> windows = new HashMap<>();
    private final int limit;
    private long day = -1;
    private int used;
    private final Load load;
    BoardCache(int limit, Load load) { this.limit = limit; this.load = load; }

    static BoardCache fromEnvironment(HttpClient client) {
        var key = System.getenv("FIDS_RAPIDAPI_KEY");
        if (key == null || key.isBlank()) return null;
        int limit = Integer.parseInt(System.getenv().getOrDefault("FIDS_DAILY_REQUESTS", "0"));
        if (limit <= 0) return null;
        return new BoardCache(limit, iata -> {
            String host = "aerodatabox.p.rapidapi.com";
            var uri = URI.create("https://" + host + "/flights/airports/iata/" + iata +
                "?offsetMinutes=-120&durationMinutes=720&direction=Both&withLeg=false&withCancelled=true" +
                "&withCodeshared=false&withCargo=false&withPrivate=false&withLocation=false");
            var req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(18))
                .header("X-RapidAPI-Host",host).header("X-RapidAPI-Key",key).GET().build();
            var response = client.send(req, HttpResponse.BodyHandlers.ofString());
            return new OpenSkyProxy.Upstream(response.statusCode(), response.body(), null);
        });
    }

    synchronized OpenSkyProxy.Reply get(Map<String,String> params, long now) throws IOException, InterruptedException {
        String code = params.getOrDefault("iata","");
        if (params.size()!=1 || !Set.of("LGW","LHR","IST","SAW","TGD","TIV").contains(code))
            return new OpenSkyProxy.Reply(400,null,0);
        var cached = windows.get(code);
        if (cached != null && cached.expires > now) return cached.reply;
        if (day != now / 86400) { day = now / 86400; used = 0; }
        if (used >= limit) return new OpenSkyProxy.Reply(429,null,86400-now%86400);
        used++;
        var res = load.fetch(code);
        if (res.status()!=200) {
            int status = Set.of(401,403,429).contains(res.status()) ? res.status() : 502;
            var error = new OpenSkyProxy.Reply(status,null,60);
            windows.put(code,new Entry(now+60,error));
            return error;
        }
        try {
            var data = JsonParser.parseString(res.body()).getAsJsonObject();
            if (!(data.has("departures") && data.get("departures").isJsonArray()) &&
                !(data.has("arrivals") && data.get("arrivals").isJsonArray()))
                return new OpenSkyProxy.Reply(502,null,0);
            var reply = new OpenSkyProxy.Reply(200, Map.of("receivedAt",now*1000,"board",data),0);
            windows.put(code, new Entry(now+300,reply));
            return reply;
        } catch (RuntimeException invalid) { return new OpenSkyProxy.Reply(502,null,0); }
    }
}
