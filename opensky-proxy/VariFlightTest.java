import com.google.gson.*;
import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

final class VariFlightTest {
    public static void main(String[] args) throws Exception {
        long scheduled = Instant.parse("2026-12-08T12:00:00Z").getEpochSecond();
        var params = Map.of("number","TK1","dep","TGD","arr","IST","date","2026-12-08","scheduled",Long.toString(scheduled),"phase","window");
        var ledger = Files.createTempDirectory("vf-ledger");
        var count = new AtomicInteger();
        var row = Map.of("FlightNo","TK0001","FlightDepcode","TGD","FlightArrcode","IST","FlightDeptimePlanDate","2026-12-08 13:00:00","BoardGate","A3");
        var gson = new Gson();
        VariFlight.Rpc rpc = (method, input) -> {
            int attempt = count.incrementAndGet();
            if (attempt == 2) throw new IOException("fixture upstream error");
            var data = attempt == 3 ? Map.of("FlightNo","LH1") : row;
            return gson.toJsonTree(Map.of(
                    "structuredContent", Map.of("data", List.of(data)),
                    "content", List.of(Map.of("type", "text", "text", "Flight details are available."))))
                    .getAsJsonObject();
        };
        var service = new VariFlight(ledger,rpc);
        check("control".equals(VariFlight.phaseSlot("control",600,scheduled-600)));
        check(VariFlight.phaseSlot("control",601,scheduled-601)==null);
        check(("followup_"+Math.floorDiv(scheduled,900)).equals(VariFlight.phaseSlot("followup",0,scheduled)));
        check(VariFlight.slot(600)==0);
        check(service.lookup(params,scheduled-18001).status()==204);
        try (var pool=Executors.newFixedThreadPool(2)) {
            var first = service;
            Callable<OpenSkyProxy.Reply> fetch = () -> first.lookup(params,scheduled-18000);
            var one=pool.submit(fetch);
            var two=pool.submit(fetch);
            check(one.get().body().equals(two.get().body()));
        }
        service = new VariFlight(ledger,rpc);
        check(service.lookup(params,scheduled-17100).status()==200);
        check(service.lookup(params,scheduled-17099).status()==204);
        try { service.lookup(params,scheduled-10800); throw new AssertionError(); } catch(IOException expected) {}
        check(service.lookup(params,scheduled-10799).status()==204);
        check(service.lookup(params,scheduled-3600).status()==204);
        check(service.lookup(params,scheduled).status()==204);
        var controlParams = new java.util.HashMap<>(params);
        controlParams.put("phase", "control");
        check(service.lookup(controlParams,scheduled-600).status()==200);
        check(service.lookup(controlParams,scheduled-599).status()==200);
        var followupParams = new java.util.HashMap<>(params);
        followupParams.put("phase", "followup");
        check(service.lookup(followupParams,scheduled+900).status()==200);
        check(service.lookup(followupParams,scheduled+901).status()==200);
        check(count.get()==5);
        searchesByNumberAndDate();
        parsesSseResponseAfterProgressNotification();
        preservesLeadingZeroNumberAndMatchesCanonicalResponse();
        returnsCategorizedEmptyResponse();
        surfacesToolErrors();
        categorizesProviderAndParseFailures();
        rotatesAndFailsOverAcrossTwoStreams();
        System.out.println("VariFlight fixtures passed");
    }

    private static void searchesByNumberAndDate() throws Exception {
        var calls = new AtomicInteger();
        var gson = new Gson();
        var fromTgd = Map.of("FlightNo", "TK0001", "FlightDepcode", "TGD", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-08 13:00:00", "FlightArrtimePlanDate", "2026-12-08 15:00:00",
                "FlightState", "scheduled", "BoardGate", "A3", "FlightDeptimeDate", "2026-12-08 13:07:00",
                "CheckinTable", "12");
        var fromSvo = Map.of("FlightNo", "TK0001", "FlightDepcode", "SVO", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-08 14:00:00");
        var suffixed = Map.of("FlightNo", "TK0001A", "FlightDepcode", "TGD", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-08 16:00:00");
        var wrongDate = Map.of("FlightNo", "TK0001", "FlightDepcode", "TGD", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-09 13:00:00");
        VariFlight.Rpc rpc = (method, input) -> {
            check(method.equals("tools/call"));
            calls.incrementAndGet();
            var args = (Map<?,?>) input.get("arguments");
            check("TK1".equals(args.get("fnum")));
            check("2026-12-08".equals(args.get("date")));
            if (args.containsKey("dep")) {
                check("SVO".equals(args.get("dep")));
                check("IST".equals(args.get("arr")));
            }
            var rows = new Object[]{fromTgd, fromSvo, suffixed, wrongDate};
            return gson.toJsonTree(Map.of("content", new Object[]{Map.of("text", gson.toJson(Map.of("data", rows)))}))
                    .getAsJsonObject();
        };
        var service = new VariFlight(Files.createTempDirectory("vf-search"), rpc);
        var reply = service.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
        check(reply.status() == 200 && flights(reply).size() == 2);
        var first = (JsonObject) flights(reply).get(0);
        check(first.get("flightNumber").getAsString().equals("TK1"));
        check(first.get("departureIata").getAsString().equals("TGD"));
        check(first.get("departureGate").getAsString().equals("A3"));
        check(first.get("departureActual").getAsString().equals("2026-12-08 13:07:00"));
        check(first.get("checkInDesk").getAsString().equals("12"));
        check(first.get("observedAt").getAsLong() == 1_796_700_000L);
        check("matched".equals(diagnostic(reply).get("category")));
        check(((Number) diagnostic(reply).get("providerStatus")).intValue() == 200);

        var route = service.search(Map.of("number", "TK1", "date", "2026-12-08", "dep", "SVO", "arr", "IST"),
                1_796_700_000L);
        check(route.status() == 200 && flights(route).size() == 1);
        var suffix = service.search(Map.of("number", "TK1A", "date", "2026-12-08"), 1_796_700_000L);
        check(suffix.status() == 400 && calls.get() == 2);
        check(service.search(Map.of("number", "TK1AA", "date", "2026-12-08"), 1_796_700_000L).status() == 400);

        var structuredFlight = Map.of("FlightNo", "TK0001", "FlightDepcode", "TGD", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-08 13:00:00");
        VariFlight structured = new VariFlight(null, (method, input) -> gson.toJsonTree(Map.of(
                "content", new Object[]{Map.of("type", "text", "text", "Flight details are available.")},
                "structuredContent", Map.of("data", new Object[]{structuredFlight})
        )).getAsJsonObject());
        var structuredReply = structured.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
        check(structuredReply.status() == 200 && flights(structuredReply).size() == 1);
        check("matched".equals(diagnostic(structuredReply).get("category")));

        String fencedJson = "```json\n" + gson.toJson(Map.of("data", new Object[]{structuredFlight})) + "\n```";
        VariFlight fenced = new VariFlight(null, (method, input) -> gson.toJsonTree(Map.of(
                "content", new Object[]{Map.of("type", "text", "text", fencedJson)}
        )).getAsJsonObject());
        var fencedReply = fenced.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
        check(fencedReply.status() == 200 && flights(fencedReply).size() == 1);

        String pythonDetails = "Flight details: {'code': 200, 'message': 'Success', 'data': [{'FlightNo': 'TK0001', 'FlightDepcode': 'TGD', 'FlightArrcode': 'IST', 'FlightDeptimePlanDate': '2026-12-08 13:00:00', 'FlightYear': None}]}";
        VariFlight pythonFlight = new VariFlight(null, (method, input) -> gson.toJsonTree(Map.of(
                "content", new Object[]{Map.of("type", "text", "text", pythonDetails)}
        )).getAsJsonObject());
        var pyReply = pythonFlight.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
        check(pyReply.status() == 200 && flights(pyReply).size() == 1);

        String pyErrorDetails = "Flight details: {'code': 200, 'message': 'Success', 'data': {'error_code': 10, 'error': 'not found'}}";
        VariFlight pyErrorFlight = new VariFlight(null, (method, input) -> gson.toJsonTree(Map.of(
                "content", new Object[]{Map.of("type", "text", "text", pyErrorDetails)}
        )).getAsJsonObject());
        var pyErrReply = pyErrorFlight.search(Map.of("number", "LH643", "date", "2026-12-13"), 1_796_700_000L);
        check(pyErrReply.status() == 200 && flights(pyErrReply).isEmpty());
        check("empty".equals(diagnostic(pyErrReply).get("category")));
    }

    private static void parsesSseResponseAfterProgressNotification() throws Exception {
        var envelope = VariFlight.parseMcpResponse("""
                event: message
                data: {"jsonrpc":"2.0","method":"notifications/progress","params":{"progress":0.5}}

                event: message
                data: {"jsonrpc":"2.0","id":1,"result":{"content":[]}}

                """);
        check(envelope.has("result"));
        check(VariFlight.parseEnvelopeResult(envelope).has("content"));
    }

    private static void preservesLeadingZeroNumberAndMatchesCanonicalResponse() throws Exception {
        var calls = new AtomicInteger();
        var gson = new Gson();
        var matching = Map.of("FlightNo", "PC398", "FlightDepcode", "TGD", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-08 13:00:00");
        var duplicate = Map.of("FlightNo", "PC0398", "FlightDepcode", "TGD", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-08 13:00:00");
        var wrongRoute = Map.of("FlightNo", "PC398", "FlightDepcode", "SAW", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-08 13:00:00");
        var wrongDate = Map.of("FlightNo", "PC398", "FlightDepcode", "TGD", "FlightArrcode", "IST",
                "FlightDeptimePlanDate", "2026-12-09 13:00:00");
        VariFlight.Rpc rpc = (method, input) -> {
            check(method.equals("tools/call"));
            calls.incrementAndGet();
            var args = (Map<?,?>) input.get("arguments");
            check("PC0398".equals(args.get("fnum")));
            check("2026-12-08".equals(args.get("date")));
            check("TGD".equals(args.get("dep")) && "IST".equals(args.get("arr")));
            return gson.toJsonTree(Map.of("content", new Object[]{Map.of("text",
                    gson.toJson(Map.of("data", new Object[]{matching, duplicate, wrongRoute, wrongDate})))}))
                    .getAsJsonObject();
        };
        var service = new VariFlight(Files.createTempDirectory("vf-leading-zero"), rpc);
        var reply = service.search(Map.of("number", "PC0398", "date", "2026-12-08", "dep", "TGD", "arr", "IST"),
                1_796_700_000L);
        check(reply.status() == 200 && flights(reply).size() == 1);
        check("PC398".equals(((JsonObject) flights(reply).get(0)).get("flightNumber").getAsString()));
        Map<?,?> diagnostic = diagnostic(reply);
        check("PC0398".equals(diagnostic.get("fnum")));
        check("2026-12-08".equals(diagnostic.get("date")));
        check("TGD".equals(diagnostic.get("dep")) && "IST".equals(diagnostic.get("arr")));
        check("tools/call".equals(diagnostic.get("mcpMethod")));
        check("matched".equals(diagnostic.get("category")));
        check(((Number) diagnostic.get("proxyStatus")).intValue() == 200);
        check(((Number) diagnostic.get("providerStatus")).intValue() == 200);
        check(((Number) diagnostic.get("parsedRows")).intValue() == 4);
        check(((Number) diagnostic.get("matchedRows")).intValue() == 2);
        check(calls.get() == 1);
        check(service.search(Map.of("number", "PC00000", "date", "2026-12-08"), 1_796_700_000L).status() == 400);
        check(calls.get() == 1);
        try {
            VariFlight.parseEnvelopeResult(JsonParser.parseString("""
                    {"result":{"isError":true,"content":[{"text":"provider rejected search"}]}}
                    """).getAsJsonObject());
            throw new AssertionError();
        } catch (VariFlight.UpstreamFailure expected) {
            check("tool_error".equals(expected.category));
            check(expected.providerStatus == 200);
        }
    }

    private static void returnsCategorizedEmptyResponse() throws Exception {
        var calls = new AtomicInteger();
        var gson = new Gson();
        VariFlight service = new VariFlight(null, (method, params) -> {
            calls.incrementAndGet();
            return gson.toJsonTree(Map.of("content", new Object[]{Map.of("text", "{\"data\":[]}")})).getAsJsonObject();
        });
        var reply = service.search(Map.of("number", "PC0398", "date", "2026-12-08"), 1_796_700_000L);
        check(reply.status() == 200 && flights(reply).isEmpty());
        check("empty".equals(diagnostic(reply).get("category")));
        check(((Number) diagnostic(reply).get("parsedRows")).intValue() == 0);
        check(((Number) diagnostic(reply).get("matchedRows")).intValue() == 0);
        check(calls.get() == 1);
    }

    private static void surfacesToolErrors() throws Exception {
        VariFlight service = new VariFlight(null, (method, params) -> new Gson().toJsonTree(Map.of(
                "content", new Object[]{Map.of("text", "Error executing tool: provider rejected flight search")}
        )).getAsJsonObject());
        try {
            service.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
            throw new AssertionError();
        } catch (VariFlight.UpstreamFailure expected) {
            check(expected.providerStatus == 200);
            check("tool_error".equals(expected.category));
            check(expected.getMessage().contains("provider rejected flight search"));
            var failure = service.searchFailure(Map.of("number", "TK1", "date", "2026-12-08"),
                    expected.category, expected.providerStatus);
            check(failure.status() == 502);
            check("tool_error".equals(diagnostic(failure).get("category")));
            check(!failure.body().toString().contains("provider rejected flight search"));
        }
    }

    private static void categorizesProviderAndParseFailures() throws Exception {
        VariFlight providerFailure = new VariFlight(null, (method, params) -> {
            throw new VariFlight.UpstreamFailure(403, "secret-bearing provider body", "provider_http_error");
        });
        try {
            providerFailure.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
            throw new AssertionError();
        } catch (VariFlight.UpstreamFailure expected) {
            var failure = providerFailure.searchFailure(Map.of("number", "TK1", "date", "2026-12-08"),
                    expected.category, expected.providerStatus);
            check("provider_http_error".equals(diagnostic(failure).get("category")));
            check(((Number) diagnostic(failure).get("providerStatus")).intValue() == 403);
            check(!diagnostic(failure).containsKey("parsedRows"));
            check(!diagnostic(failure).containsKey("matchedRows"));
            check(!failure.body().toString().contains("secret-bearing provider body"));
        }

        VariFlight malformed = new VariFlight(null, (method, params) -> new Gson().toJsonTree(Map.of(
                "content", new Object[]{Map.of("text", "not JSON")}
        )).getAsJsonObject());
        try {
            malformed.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
            throw new AssertionError();
        } catch (VariFlight.UpstreamFailure expected) {
            check("parse_error".equals(expected.category));
            var failure = malformed.searchFailure(Map.of("number", "TK1", "date", "2026-12-08"),
                    expected.category, expected.providerStatus);
            check("parse_error".equals(diagnostic(failure).get("category")));
            check(!diagnostic(failure).containsKey("parsedRows"));
            check(!diagnostic(failure).containsKey("matchedRows"));
        }

        VariFlight unknownShape = new VariFlight(null, (method, params) -> new Gson().toJsonTree(Map.of(
                "content", new Object[]{Map.of("text", "{\"unexpected\":[]}")}
        )).getAsJsonObject());
        try {
            unknownShape.search(Map.of("number", "TK1", "date", "2026-12-08"), 1_796_700_000L);
            throw new AssertionError();
        } catch (VariFlight.UpstreamFailure expected) {
            check("parse_error".equals(expected.category));
        }
    }

    private static void rotatesAndFailsOverAcrossTwoStreams() throws Exception {
        var gson = new Gson();
        var s1Calls = new AtomicInteger();
        var s2Calls = new AtomicInteger();
        VariFlight.Rpc s1 = (method, params) -> {
            int n = s1Calls.incrementAndGet();
            if (n == 2) throw new VariFlight.UpstreamFailure(429, "VariFlight HTTP 429", "provider_http_error");
            return gson.toJsonTree(Map.of("tools", List.of(Map.of("name", "searchFlightsByNumber")))).getAsJsonObject();
        };
        VariFlight.Rpc s2 = (method, params) -> {
            s2Calls.incrementAndGet();
            return gson.toJsonTree(Map.of("tools", List.of(Map.of("name", "searchFlightsByNumber")))).getAsJsonObject();
        };
        var dual = new VariFlight(null, VariFlight.multiStreamRpc(List.of(s1, s2)), 2);
        var h1 = dual.health(); // uses stream 1
        var h2 = dual.health(); // stream 1 fails (429) -> switches to stream 2
        var h3 = dual.health(); // stays on stream 2 (no wasted call on exhausted stream 1)
        check(h1.status() == 200 && h2.status() == 200 && h3.status() == 200);
        check(Integer.valueOf(2).equals(((Map<?,?>) h1.body()).get("streams")));
        check(s1Calls.get() == 2);
        check(s2Calls.get() == 2);

        // Non-recoverable tool_error must NOT fail over and waste the second stream's quota
        var t1Calls = new AtomicInteger();
        var t2Calls = new AtomicInteger();
        VariFlight.Rpc t1 = (method, params) -> {
            t1Calls.incrementAndGet();
            throw new VariFlight.UpstreamFailure(200, "Bad arguments", "tool_error");
        };
        VariFlight.Rpc t2 = (method, params) -> {
            t2Calls.incrementAndGet();
            return gson.toJsonTree(Map.of("tools", List.of(Map.of("name", "searchFlightsByNumber")))).getAsJsonObject();
        };
        var noWaste = new VariFlight(null, VariFlight.multiStreamRpc(List.of(t1, t2)), 2);
        try {
            noWaste.health();
            throw new AssertionError();
        } catch (VariFlight.UpstreamFailure expected) {
            check("tool_error".equals(expected.category));
        }
        check(t1Calls.get() == 1 && t2Calls.get() == 0);
    }

    private static List<?> flights(OpenSkyProxy.Reply reply) {
        return (List<?>) ((Map<?,?>) reply.body()).get("flights");
    }

    private static Map<?,?> diagnostic(OpenSkyProxy.Reply reply) {
        return (Map<?,?>) ((Map<?,?>) reply.body()).get("diagnostic");
    }

    static void check(boolean result) { if (!result) throw new AssertionError(); }
}
