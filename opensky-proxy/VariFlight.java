import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.net.http.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

final class VariFlight {
    interface Rpc { JsonObject request(String method, Map<String, ?> params) throws IOException, InterruptedException; }
    static final class UpstreamFailure extends IOException {
        final int providerStatus;
        final String category;
        UpstreamFailure(int providerStatus, String message, String category) {
            super(message);
            this.providerStatus = providerStatus;
            this.category = category;
        }
    }

    record StreamConfig(String endpoint, String key) {}

    private final Rpc rpc;
    private final Path ledger;
    private final int streamCount;

    VariFlight(Path ledger, Rpc rpc) { this(ledger, rpc, 1); }

    VariFlight(Path ledger, Rpc rpc, int streamCount) {
        this.ledger = ledger;
        this.rpc = rpc;
        this.streamCount = Math.max(1, streamCount);
    }

    static VariFlight connectFromEnvironment(Path ledger, HttpClient client) {
        String defaultUrl = System.getenv("VARIFLIGHT_API_URL");
        if (defaultUrl == null || defaultUrl.isBlank()) {
            defaultUrl = "https://ai.variflight.com/servers/aviation/mcp";
        }
        String secondUrl = System.getenv("VARIFLIGHT_API_URL_2");
        if (secondUrl == null || secondUrl.isBlank()) secondUrl = defaultUrl;

        var streams = new ArrayList<StreamConfig>();
        addStream(streams, defaultUrl, System.getenv("VARIFLIGHT_API_KEY"));
        addStream(streams, secondUrl, System.getenv("VARIFLIGHT_API_KEY_2"));
        return connectStreams(streams, ledger, client);
    }

    private static void addStream(List<StreamConfig> streams, String endpoint, String rawKey) {
        if (rawKey == null || rawKey.isBlank()) return;
        for (String part : rawKey.split(",")) {
            String key = part.strip();
            if (!key.isEmpty()) streams.add(new StreamConfig(endpoint.strip(), key));
        }
    }

    static VariFlight connect(String key, Path ledger, HttpClient client) {
        if (key == null || key.isBlank()) return null;
        String apiUrl = System.getenv("VARIFLIGHT_API_URL");
        if (apiUrl == null || apiUrl.isBlank()) {
            apiUrl = "https://ai.variflight.com/servers/aviation/mcp";
        }
        var streams = new ArrayList<StreamConfig>();
        addStream(streams, apiUrl, key);
        return connectStreams(streams, ledger, client);
    }

    static VariFlight connectStreams(List<StreamConfig> streams, Path ledger, HttpClient client) {
        if (streams == null || streams.isEmpty()) return null;
        List<Rpc> rpcs = streams.stream().map(s -> httpRpc(s.endpoint(), s.key(), client)).toList();
        return new VariFlight(ledger, multiStreamRpc(rpcs), rpcs.size());
    }

    private static boolean shouldFailover(IOException error) {
        if (!(error instanceof UpstreamFailure uf)) return true;
        return uf.providerStatus == 401 || uf.providerStatus == 403 || uf.providerStatus == 429 || uf.providerStatus >= 500;
    }

    static Rpc multiStreamRpc(List<Rpc> rpcs) {
        final Object gate = new Object();
        if (rpcs.size() == 1) {
            Rpc single = rpcs.get(0);
            return (method, params) -> {
                synchronized (gate) {
                    return single.request(method, params);
                }
            };
        }
        var active = new java.util.concurrent.atomic.AtomicInteger(0);
        return (method, params) -> {
            synchronized (gate) {
                int start = Math.floorMod(active.get(), rpcs.size());
                IOException lastIo = null;
                for (int offset = 0; offset < rpcs.size(); offset++) {
                    int idx = (start + offset) % rpcs.size();
                    try {
                        JsonObject res = rpcs.get(idx).request(method, params);
                        if (offset > 0) active.set(idx);
                        return res;
                    } catch (IOException error) {
                        if (!shouldFailover(error)) throw error;
                        lastIo = error;
                    }
                }
                throw lastIo;
            }
        };
    }

    private static Rpc httpRpc(String endpoint, String key, HttpClient client) {
        return (method, params) -> {
            var requestBody = new LinkedHashMap<String,Object>();
            requestBody.put("jsonrpc", "2.0");
            requestBody.put("id", 1);
            requestBody.put("method", method);
            if (!params.isEmpty()) requestBody.put("params", params);
            String body = new Gson().toJson(requestBody);
            var req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(30)).header("X-API-Key",key)
                .header("Content-Type","application/json").header("Accept","application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            var response = client.send(req, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new UpstreamFailure(response.statusCode(), "VariFlight HTTP " + response.statusCode(), "provider_http_error");
            }
            return parseEnvelopeResult(parseMcpResponse(response.body()));
        };
    }

    static JsonObject parseMcpResponse(String body) throws UpstreamFailure {
        String payload = body == null ? "" : body.strip();
        if (payload.startsWith("{")) {
            try {
                return JsonParser.parseString(payload).getAsJsonObject();
            } catch (RuntimeException malformed) {
                throw new UpstreamFailure(200, "VariFlight MCP returned invalid JSON", "parse_error");
            }
        }
        for (String message : sseMessages(payload)) {
            try {
                JsonObject envelope = JsonParser.parseString(message).getAsJsonObject();
                if (envelope.has("result") || envelope.has("error")) return envelope;
            } catch (RuntimeException ignored) {
                // Ignore non-JSON SSE events and select the JSON-RPC response event.
            }
        }
        throw new UpstreamFailure(200, "VariFlight MCP returned no JSON response", "parse_error");
    }

    private static List<String> sseMessages(String body) {
        List<String> messages = new ArrayList<>();
        StringBuilder data = new StringBuilder();
        for (String line : body.lines().toList()) {
            if (line.isEmpty()) {
                if (!data.isEmpty()) messages.add(data.toString());
                data.setLength(0);
                continue;
            }
            String field = line.stripLeading();
            if (field.startsWith("data:")) {
                if (!data.isEmpty()) data.append('\n');
                data.append(field.substring(5).stripLeading());
            }
        }
        if (!data.isEmpty()) messages.add(data.toString());
        return messages;
    }

    static JsonObject parseEnvelopeResult(JsonObject envelope) throws UpstreamFailure {
        JsonObject rpcError = envelope.getAsJsonObject("error");
        if (rpcError != null) {
            String message = field(rpcError, "message");
            throw new UpstreamFailure(200, message == null ? "VariFlight MCP request failed" : message, "mcp_error");
        }
        JsonObject result = envelope.getAsJsonObject("result");
        if (result == null) throw new UpstreamFailure(200, "VariFlight MCP response has no result", "parse_error");
        if (result.has("isError") && result.get("isError").getAsBoolean()) {
            throw new UpstreamFailure(200, resultError(result), "tool_error");
        }
        return result;
    }

    private static String resultError(JsonObject result) {
        JsonArray content = result.has("content") && result.get("content").isJsonArray()
            ? result.getAsJsonArray("content") : new JsonArray();
        for (JsonElement block : content) {
            if (!block.isJsonObject()) continue;
            String message = field(block.getAsJsonObject(), "text");
            if (message != null && !message.isBlank()) return message.substring(0, Math.min(message.length(), 240));
        }
        return "VariFlight tool returned an error";
    }

    private static void throwIfToolError(String content) throws UpstreamFailure {
        String message = content.stripLeading();
        if (message.startsWith("Error executing tool")) {
            throw new UpstreamFailure(200, message.substring(0, Math.min(message.length(), 240)), "tool_error");
        }
    }

    OpenSkyProxy.Reply health() throws IOException, InterruptedException {
        for (var tool : rpc.request("tools/list", Map.of()).getAsJsonArray("tools")) {
            if ("searchFlightsByNumber".equals(field(tool.getAsJsonObject(),"name")))
                return new OpenSkyProxy.Reply(200, Map.of("status","ready","streams",streamCount), 0);
        }
        throw new IOException("Flight lookup unavailable");
    }

    OpenSkyProxy.Reply search(Map<String,String> p, long now) throws IOException, InterruptedException {
        String number=p.getOrDefault("number", ""), date=p.getOrDefault("date", "");
        String dep=p.getOrDefault("dep", ""), arr=p.getOrDefault("arr", "");
        boolean hasRoute=p.containsKey("dep") || p.containsKey("arr");
        if ((p.size()!=2 && p.size()!=4) || !number.matches("(?:[A-Z][A-Z0-9]|[0-9][A-Z])(?=[0-9]*[1-9])[0-9]{1,4}")
            || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || p.containsKey("dep")!=p.containsKey("arr")
            || hasRoute && (!dep.matches("[A-Z]{3}") || !arr.matches("[A-Z]{3}") || dep.equals(arr)))
            return new OpenSkyProxy.Reply(400, null, 0);
        try { LocalDate.parse(date); }
        catch (DateTimeException invalid) { return new OpenSkyProxy.Reply(400, null, 0); }

        var args=new LinkedHashMap<String,String>();
        args.put("fnum", number);
        args.put("date", date);
        if (hasRoute) { args.put("dep", dep); args.put("arr", arr); }
        var result=rpc.request("tools/call", Map.of("name", "searchFlightsByNumber", "arguments", args));
        var matches=new ArrayList<JsonObject>();
        int parsedRows = collectToolResult(result, args, matches);
        var flights=new ArrayList<JsonObject>();
        var seen=new HashSet<String>();
        for (var row : matches) {
            String key=normalizeNumber(field(row, "FlightNo")) + "|" + field(row, "FlightDepcode") + "|" +
                field(row, "FlightArrcode") + "|" + field(row, "FlightDeptimePlanDate");
            if (seen.add(key)) flights.add(searchResult(row, now));
        }
        String category = matches.isEmpty() ? (parsedRows == 0 ? "empty" : "unmatched") : "matched";
        Map<String,Object> body = new LinkedHashMap<>();
        body.put("flights", List.copyOf(flights));
        body.put("diagnostic", searchDiagnostic(args, 200, 200, parsedRows, matches.size(), category));
        return new OpenSkyProxy.Reply(200, body, 0);
    }

    OpenSkyProxy.Reply searchFailure(Map<String,String> params, String category, Integer providerStatus) {
        Map<String,Object> body = new LinkedHashMap<>();
        body.put("flights", List.of());
        body.put("diagnostic", searchDiagnostic(params, 502, providerStatus, null, null, category));
        body.put("error", errorMessage(category));
        if (providerStatus != null) body.put("providerStatus", providerStatus);
        return new OpenSkyProxy.Reply(502, body, 0);
    }

    private static Map<String,Object> searchDiagnostic(Map<String,String> params, int proxyStatus,
            Integer providerStatus, Integer parsedRows, Integer matchedRows, String category) {
        Map<String,Object> diagnostic = new LinkedHashMap<>();
        diagnostic.put("fnum", params.getOrDefault("fnum", params.getOrDefault("number", "")));
        diagnostic.put("date", params.getOrDefault("date", ""));
        if (params.containsKey("dep")) diagnostic.put("dep", params.get("dep"));
        if (params.containsKey("arr")) diagnostic.put("arr", params.get("arr"));
        diagnostic.put("mcpMethod", "tools/call");
        diagnostic.put("proxyStatus", proxyStatus);
        if (providerStatus != null) diagnostic.put("providerStatus", providerStatus);
        if (parsedRows != null) diagnostic.put("parsedRows", parsedRows);
        if (matchedRows != null) diagnostic.put("matchedRows", matchedRows);
        diagnostic.put("category", category);
        return diagnostic;
    }

    private static String errorMessage(String category) {
        return switch (category) {
            case "provider_http_error" -> "VariFlight provider returned an HTTP error";
            case "tool_error" -> "VariFlight search tool returned an error";
            case "mcp_error" -> "VariFlight MCP returned an error";
            case "transport_error" -> "VariFlight MCP transport failed";
            case "parse_error" -> "VariFlight MCP response could not be parsed";
            default -> "VariFlight search failed";
        };
    }

    static int slot(long remaining) {
        for (int hour : new int[]{5,3,1}) {
            if (remaining <= hour*3600L && remaining >= hour*3600L-900) return hour;
        }
        return 0;
    }

    static String phaseSlot(String phase, long remaining, long now) {
        return switch (phase) {
            case "window" -> {
                int hour=slot(remaining);
                yield hour==0 ? null : Integer.toString(hour);
            }
            case "control" -> remaining >= -900 && remaining <= 600 ? "control" : null;
            case "followup" -> "followup_" + Math.floorDiv(now, 900);
            default -> null;
        };
    }

    synchronized OpenSkyProxy.Reply lookup(Map<String,String> p, long now) throws IOException, InterruptedException {
        String number=p.getOrDefault("number",""), date=p.getOrDefault("date",""), dep=p.getOrDefault("dep",""), arr=p.getOrDefault("arr","");
        String scheduled=p.getOrDefault("scheduled",""), phase=p.getOrDefault("phase","window");
        if ((p.size()!=5 && p.size()!=6) || !number.matches("(?:[A-Z][A-Z0-9]|[0-9][A-Z])(?=[0-9]*[1-9])[0-9]{1,4}")
            || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}") || !scheduled.matches("[0-9]{1,11}")
            || !dep.matches("[A-Z]{3}") || !arr.matches("[A-Z]{3}") || dep.equals(arr)
            || !java.util.Set.of("window", "control", "followup").contains(phase))
            return new OpenSkyProxy.Reply(400,null,0);
        long epoch=Long.parseLong(scheduled);
        var utcDay=Instant.ofEpochSecond(epoch).atZone(ZoneOffset.UTC).toLocalDate();
        if (Math.abs(utcDay.toEpochDay()-LocalDate.parse(date).toEpochDay())>1) return new OpenSkyProxy.Reply(400,null,0);
        String phaseSlot=phaseSlot(phase,epoch-now,now);
        if (phaseSlot==null) return new OpenSkyProxy.Reply(204,null,0);
        Files.createDirectories(ledger);
        // Stable across schedule changes and devices. Create the reservation before any billable operation.
        Path marker=ledger.resolve(date+"_"+number+"_"+dep+"_"+arr+"_"+phaseSlot);
        Path cached=marker.resolveSibling(marker.getFileName()+".json");
        try { Files.createFile(marker); }
        catch (FileAlreadyExistsException used) {
            return Files.exists(cached) ? new OpenSkyProxy.Reply(200,JsonParser.parseString(Files.readString(cached)),0)
                : new OpenSkyProxy.Reply(204,null,0);
        }
        var args=Map.of("fnum",number,"date",date,"dep",dep,"arr",arr);
        var result=rpc.request("tools/call",Map.of("name","searchFlightsByNumber","arguments",args));
        var matches=new ArrayList<JsonObject>();
        collectToolResult(result, args, matches);
        if (matches.size()!=1) return new OpenSkyProxy.Reply(204,null,0);
        JsonObject flight=matches.get(0), out=new JsonObject();
        out.addProperty("observedAt",now);
        for (var pair : Map.of("status","FlightState","gate","BoardGate","terminal","FlightHTerminal",
                "arrivalTerminal","FlightTerminal","desk","CheckinTable|CheckInTable","scheduled","FlightDeptimePlanDate",
                "estimated","FlightDeptimeReadyDate","actual","FlightDeptimeDate|FlightDeptimeActDate",
                "arrivalEstimated","FlightArrtimeReadyDate","arrivalActual","FlightArrtimeDate|FlightArrtimeActDate").entrySet()) {
            String value=field(flight,pair.getValue());
            if (value!=null && !value.isBlank()) out.addProperty(pair.getKey(),value);
        }
        Path tmp=Files.createTempFile(ledger,"result",".tmp");
        try {
            Files.writeString(tmp,out.toString());
            Files.move(tmp,cached,StandardCopyOption.ATOMIC_MOVE);
        } finally { Files.deleteIfExists(tmp); }
        return new OpenSkyProxy.Reply(200,out,0);
    }

    private static int collectToolResult(JsonObject result, Map<String,String> args, List<JsonObject> matches)
            throws UpstreamFailure {
        int parsedRows=0;
        JsonElement structuredContent = result.get("structuredContent");
        if (structuredContent != null && !structuredContent.isJsonNull()) {
            try {
                parsedRows = collect(structuredContent, args, matches);
            } catch (RuntimeException malformed) {
                throw new UpstreamFailure(200, "VariFlight MCP response could not be parsed", "parse_error");
            }
        } else {
            JsonElement content = result.get("content");
            if (content == null || !content.isJsonArray()) {
                throw new UpstreamFailure(200, "VariFlight MCP tool result has no content", "parse_error");
            }
            boolean decodedPayload = false;
            for (JsonElement block : content.getAsJsonArray()) {
                if (!block.isJsonObject()) continue;
                String value=field(block.getAsJsonObject(), "text");
                if (value == null || value.isBlank()) continue;
                throwIfToolError(value);
                try {
                    parsedRows += collect(parseToolText(value), args, matches);
                    decodedPayload = true;
                } catch (RuntimeException malformed) {
                    // A tool may include a human-readable text block beside its JSON result.
                }
            }
            if (!decodedPayload) {
                throw new UpstreamFailure(200, "VariFlight MCP response could not be parsed", "parse_error");
            }
        }
        return parsedRows;
    }

    private static int collect(JsonElement node, Map<String,String> args, List<JsonObject> matches) {
        if (node==null || node.isJsonNull()) return 0;
        if (node.isJsonArray()) {
            int rows=0;
            for (var item:node.getAsJsonArray()) rows += collect(item,args,matches);
            return rows;
        }
        if (!node.isJsonObject()) throw new IllegalArgumentException("Unsupported flight payload shape");
        var row=node.getAsJsonObject();
        if (row.has("error_code") && row.get("error_code").isJsonPrimitive()) {
            try {
                if (row.get("error_code").getAsInt() != 0) return 0;
            } catch (Exception ignored) {}
        }
        for (String wrapper : List.of("data", "flights", "results", "list", "items", "result")) {
            if (row.has(wrapper)) return collect(row.get(wrapper), args, matches);
        }
        String flightNumber = field(row, "FlightNo");
        if (flightNumber == null || flightNumber.isBlank()) {
            throw new IllegalArgumentException("Flight row has no FlightNo field");
        }
        int parsedRows = 1;
        // Extra legs of a diverted flight come next to the planned one.
        if (List.of("1", "2").contains(String.valueOf(field(row, "LegFlag")))) return parsedRows;
        String planned=field(row,"FlightDeptimePlanDate");
        String number=normalizeNumber(flightNumber);
        boolean sameDay = planned != null && planned.length() >= 16 && planned.substring(0,10).equals(args.get("date"))
            && (planned.charAt(10)==' ' || planned.charAt(10)=='T');
        boolean sameRoute = (!args.containsKey("dep") || args.get("dep").equals(field(row,"FlightDepcode")))
            && (!args.containsKey("arr") || args.get("arr").equals(field(row,"FlightArrcode")));
        if (parsedRows > 0 && sameDay && normalizeNumber(args.get("fnum")).equals(number) && sameRoute) matches.add(row);
        return parsedRows;
    }

    private static JsonElement parseToolText(String text) {
        String payload = text.strip();
        if (payload.startsWith("Flight details:")) {
            payload = payload.substring("Flight details:".length()).strip();
        }
        if (payload.startsWith("```")) {
            int newline = payload.indexOf('\n');
            if (newline >= 0) {
                payload = payload.substring(newline + 1).strip();
                if (payload.endsWith("```")) payload = payload.substring(0, payload.length() - 3).strip();
            }
        }
        try {
            return JsonParser.parseString(payload);
        } catch (RuntimeException notStandardJson) {
            String jsonified = pythonDictToJson(payload);
            return JsonParser.parseString(jsonified);
        }
    }

    private static String pythonDictToJson(String input) {
        StringBuilder sb = new StringBuilder(input.length());
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        boolean escaped = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (escaped) {
                sb.append(c);
                escaped = false;
                continue;
            }
            if (c == '\\') {
                sb.append(c);
                escaped = true;
                continue;
            }
            if (c == '\'') {
                if (!inDoubleQuote) {
                    inSingleQuote = !inSingleQuote;
                    sb.append('"');
                    continue;
                }
            } else if (c == '"') {
                if (!inSingleQuote) {
                    inDoubleQuote = !inDoubleQuote;
                    sb.append('"');
                    continue;
                }
            }
            sb.append(c);
        }
        String jsonStr = sb.toString();
        return jsonStr.replaceAll(":\\s*None\\b", ": null")
                      .replaceAll(":\\s*True\\b", ": true")
                      .replaceAll(":\\s*False\\b", ": false")
                      .replaceAll(",\\s*None\\b", ", null")
                      .replaceAll("\\[\\s*None\\b", "[ null");
    }

    private static JsonObject searchResult(JsonObject row, long now) {
        JsonObject out=new JsonObject();
        put(out, "flightNumber", normalizeNumber(field(row, "FlightNo")));
        String[][] fields={
            {"departureIata", "FlightDepcode"}, {"arrivalIata", "FlightArrcode"},
            {"departureScheduled", "FlightDeptimePlanDate"}, {"arrivalScheduled", "FlightArrtimePlanDate"},
            {"departureEstimated", "FlightDeptimeReadyDate"}, {"arrivalEstimated", "FlightArrtimeReadyDate"},
            {"departureActual", "FlightDeptimeDate|FlightDeptimeActDate"}, {"arrivalActual", "FlightArrtimeDate|FlightArrtimeActDate"},
            {"status", "FlightState"}, {"departureTerminal", "FlightHTerminal"},
            {"arrivalTerminal", "FlightTerminal"}, {"departureGate", "BoardGate"},
            {"checkInDesk", "CheckinTable|CheckInTable"}, {"aircraftReg", "AircraftNumber|FlightAircraftNumber|Registration"},
            {"aircraftModeS", "AircraftModeS"},
        };
        for (var field : fields) put(out, field[0], field(row, field[1]));
        out.addProperty("observedAt", now);
        return out;
    }

    private static void put(JsonObject object, String name, String value) {
        if (value!=null && !value.isBlank()) object.addProperty(name, value);
    }

    private static String normalizeNumber(String raw) {
        if (raw==null) return "";
        String value=raw.replace(" ", "").toUpperCase(Locale.ROOT);
        return value.replaceFirst("^(.{2})0+(?=[0-9])", "$1");
    }

    /** The first non-empty value. Names of the same field in different versions are separated by "|". */
    private static String field(JsonObject object,String names) {
        for (String name : names.split("\\|")) {
            JsonElement value=object.get(name);
            if (value!=null && value.isJsonPrimitive() && !value.getAsString().isBlank()) return value.getAsString().strip();
        }
        return null;
    }
}
