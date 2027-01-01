package scene.event;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 구글 시트 · 드라이브 흉내 (HTTP). 행사 탭(과 가격 탭),  폴더 하나를 메모리에 둔다 */
final class FakeGoogle {

    static final String FOLDER = "folder-1";
    static final int SHEET_ID = 77;

    /**
     * @param link    줄마다 다르면 줄바꿈으로 나눈다
     * @param formula 식 · 링크처럼 글자가 아닌 칸
     */
    record Cell(Object value, @Nullable String link, boolean formula) {
    }

    record DriveFile(String id, String name, byte[] content, Instant modifiedAt, String parent, @Nullable Long size) {
    }

    final JsonMapper json = new JsonMapper();
    final KeyPair keys;
    final HttpServer server;
    /** 행 → 칸. 첫 행은 칸 이름 */
    final List<Map<Integer, Cell>> rows = new ArrayList<>();
    /** '가격' 탭. 비었으면 탭이 하나인 시트다 */
    final List<Map<Integer, Cell>> prices = new ArrayList<>();
    final Map<String, DriveFile> files = new LinkedHashMap<>();
    /** 받은 요청 ('GET 경로?질의', 디코딩한 것) */
    final List<String> requests = new ArrayList<>();
    final List<Integer> writtenColumns = new ArrayList<>();
    String assertion = "";
    /** 이 경로 조각이 든 요청은 이 상태로 답한다 */
    @Nullable String failPath;
    int failStatus;
    /** 쓰기 바로 앞에 할 일 (그사이 사람이 시트를 고침) */
    @Nullable Runnable beforeWrite;

    FakeGoogle() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            keys = generator.generateKeyPair();
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/", this::handle);
        server.start();
        reset();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    String privateKey() {
        return Base64.getEncoder().encodeToString(keys.getPrivate().getEncoded());
    }

    RSAPublicKey publicKey() {
        return (RSAPublicKey) keys.getPublic();
    }

    void reset() {
        rows.clear();
        prices.clear();
        files.clear();
        requests.clear();
        writtenColumns.clear();
        failPath = null;
        beforeWrite = null;
        header(EventSheet.HEADER.toArray(String[]::new));
    }

    void header(String... names) {
        Map<Integer, Cell> row = new TreeMap<>();
        for (int i = 0; i < names.length; i++) {
            row.put(i, new Cell(names[i], null, false));
        }
        if (rows.isEmpty()) {
            rows.add(row);
        } else {
            rows.set(0, row);
        }
    }

    /** '행사'와 '가격' 두 탭인 시트로 */
    void twoTabs() {
        header(EventSheet.TWO_TABS.header().toArray(String[]::new));
        prices.add(cells(EventSheet.PRICE_HEADER));
    }

    static Map<Integer, Cell> cells(List<?> values) {
        Map<Integer, Cell> row = new TreeMap<>();
        for (int i = 0; i < values.size(); i++) {
            row.put(i, new Cell(values.get(i), null, false));
        }
        return row;
    }

    void fail(String path, int status) {
        failPath = path;
        failStatus = status;
    }

    void put(int row, int column, String value) {
        rows.get(row - 1).put(column, new Cell(value, null, false));
    }

    /** 칸의 값 (없으면 null). {@code row}는 시트의 행 번호 */
    @Nullable Object value(int row, int column) {
        Cell cell = rows.get(row - 1).get(column);
        return cell == null ? null : cell.value();
    }

    void file(String id, String name, byte[] content, Instant modifiedAt) {
        files.put(id, new DriveFile(id, name, content, modifiedAt, FOLDER, null));
    }

    static String md5(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("MD5").digest(content));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        String query = exchange.getRequestURI().getRawQuery();
        byte[] body = exchange.getRequestBody().readAllBytes();
        requests.add(exchange.getRequestMethod() + " " + path + (query == null ? "" : "?" + decode(query)));
        try {
            if (failPath != null && path.contains(failPath)) {
                send(exchange, failStatus, "{}".getBytes(StandardCharsets.UTF_8));
            } else if (path.equals("/token")) {
                assertion = parameters(new String(body, StandardCharsets.UTF_8)).get("assertion").getFirst();
                reply(exchange, Map.of("access_token", "token-1", "expires_in", 3600));
            } else if (!"Bearer token-1".equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                send(exchange, 401, new byte[0]);
            } else if (path.endsWith(":batchUpdate")) {
                if (beforeWrite != null) {
                    beforeWrite.run();
                }
                write(json.readTree(body));
                reply(exchange, Map.of("replies", List.of()));
            } else if (path.startsWith("/v4/spreadsheets/")) {
                reply(exchange, read(parameters(query)));
            } else if (path.equals("/drive/v3/files")) {
                reply(exchange, Map.of("files", files.values().stream().filter(f -> f.parent().equals(FOLDER))
                        .map(FakeGoogle::meta).toList()));
            } else {
                DriveFile file = files.get(path.substring(path.lastIndexOf('/') + 1));
                if (file == null) {
                    send(exchange, 404, "{}".getBytes(StandardCharsets.UTF_8));
                } else if (query.contains("alt=media")) {
                    send(exchange, 200, file.content());
                } else {
                    reply(exchange, meta(file));
                }
            }
        } catch (RuntimeException e) {
            send(exchange, 500, String.valueOf(e).getBytes(StandardCharsets.UTF_8));
        }
    }

    private static Map<String, Object> meta(DriveFile file) {
        return Map.of("id", file.id(), "name", file.name(), "md5Checksum", md5(file.content()),
                "size", String.valueOf(file.size() == null ? file.content().length : file.size()),
                "modifiedTime", file.modifiedAt().toString(), "parents", List.of(file.parent()));
    }

    private Map<String, Object> read(Map<String, List<String>> query) {
        String fields = query.get("fields").getFirst();
        if (!query.containsKey("ranges")) {
            return Map.of("sheets", (prices.isEmpty() ? List.of("행사 (진행 중)", "아카이브") : List.of("행사 (진행 중)", "행사", "가격"))
                    .stream().map(t -> Map.of("properties", Map.of("title", t))).toList());
        }
        List<Map<String, Object>> data = new ArrayList<>();
        for (String range : query.get("ranges")) {
            String[] ends = range.substring(range.indexOf('!') + 1).split(":");
            int from = column(ends[0]);
            int to = column(ends[1]);
            List<Object> rowData = new ArrayList<>();
            List<Map<Integer, Cell>> tab = range.startsWith("'가격'!") ? prices : rows;
            int columns = tab.getFirst().size();
            for (Map<Integer, Cell> row : tab) {
                List<Object> values = new ArrayList<>();
                for (int c = from; c <= Math.min(to, columns - 1); c++) {
                    values.add(cell(row.get(c), fields));
                }
                rowData.add(Map.of("values", values));
            }
            // 구글은 0을 빼고 준다
            data.add(from == 0 ? Map.of("rowData", rowData) : Map.of("startColumn", from, "rowData", rowData));
        }
        return Map.of("sheets", List.of(Map.of("properties", Map.of("sheetId", SHEET_ID), "data", data)));
    }

    /** 'A1' → 0, 'AC' → 28 */
    private static int column(String range) {
        return range.replaceAll("\\d", "").chars().reduce(0, (n, c) -> n * 26 + c - 'A' + 1) - 1;
    }

    private static Map<String, Object> cell(@Nullable Cell cell, String fields) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (cell != null) {
            out.put("formattedValue", String.valueOf(cell.value()));
            if (cell.link() != null && !cell.link().contains("\n") && fields.contains("hyperlink")) {
                out.put("hyperlink", cell.link());
            }
            // 줄마다 다른 링크는 글자 구간으로 온다
            if (cell.link() != null && cell.link().contains("\n") && fields.contains("textFormatRuns")) {
                List<Object> runs = new ArrayList<>();
                String[] lines = String.valueOf(cell.value()).split("\n", -1);
                String[] links = cell.link().split("\n", -1);
                for (int i = 0, start = 0; i < lines.length; start += lines[i].length() + 1, i++) {
                    Map<String, Object> format = links[i].isEmpty() ? Map.of() : Map.of("link", Map.of("uri", links[i]));
                    runs.add(start == 0 ? Map.of("format", format) : Map.of("startIndex", start, "format", format));
                }
                out.put("textFormatRuns", runs);
            }
            if (fields.contains("userEnteredValue")) {
                out.put("userEnteredValue", cell.formula() ? Map.of("formulaValue", "=식")
                        : cell.value() instanceof Number ? Map.of("numberValue", cell.value())
                                : Map.of("stringValue", cell.value()));
            }
        }
        return out;
    }

    private void write(JsonNode body) {
        for (JsonNode request : body.path("requests")) {
            JsonNode update = request.path("updateCells");
            JsonNode start = update.path("start");
            if (start.path("sheetId").asInt() != SHEET_ID) {
                throw new IllegalStateException("다른 탭");
            }
            int column = start.path("columnIndex").asInt();
            JsonNode value = update.path("rows").path(0).path("values").path(0).path("userEnteredValue");
            Map<Integer, Cell> row = rows.get(start.path("rowIndex").asInt());
            writtenColumns.add(column);
            if (value.hasNonNull("numberValue")) {
                row.put(column, new Cell(value.path("numberValue").asDouble(), null, false));
            } else if (value.hasNonNull("stringValue")) {
                row.put(column, new Cell(value.path("stringValue").asString(), null, false));
            } else {
                row.remove(column);
            }
        }
    }

    private static Map<String, List<String>> parameters(String query) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String pair : query.split("&")) {
            String[] parts = pair.split("=", 2);
            out.computeIfAbsent(decode(parts[0]), k -> new ArrayList<>()).add(decode(parts[1]));
        }
        return out;
    }

    private static String decode(String text) {
        return URLDecoder.decode(text, StandardCharsets.UTF_8);
    }

    private void reply(HttpExchange exchange, Object body) throws IOException {
        send(exchange, 200, json.writeValueAsBytes(body));
    }

    private static void send(HttpExchange exchange, int status, byte[] body) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }
}
