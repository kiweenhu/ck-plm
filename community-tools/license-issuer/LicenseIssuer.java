/*
 * Community-private tool. Never ship this with the CK-PLM platform.
 *
 * Standalone License issuer: keeps the ECDSA private key locally; the platform only
 * holds the public key and can never issue licenses. In private deployments the
 * platform admin credentials are handed to the customer, so issuance must stay here.
 *
 * Usage (JDK 17+, no third-party dependencies):
 *   java LicenseIssuer.java --gen-keypair       # create issuer-private.key / issuer-public.key once
 *   java LicenseIssuer.java                     # start local UI at http://127.0.0.1:8099
 *
 * The private key comes from env PLM_LICENSE_PRIVATE_KEY (base64) or issuer-private.key
 * in the working directory. Copy issuer-public.key into the platform config
 * plm.license.public-key (or env PLM_LICENSE_PUBLIC_KEY).
 *
 * NOTE: this source file is intentionally ASCII-only so single-file source launch
 * works even on Windows with a GBK system encoding. The UI text lives in issuer-page.html.
 */

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;

public class LicenseIssuer {

    private static final String PREFIX = "CKPLM2";
    private static final String PRIVATE_KEY_FILE = "issuer-private.key";
    private static final String PUBLIC_KEY_FILE = "issuer-public.key";
    private static final String PAGE_FILE = "issuer-page.html";
    private static PrivateKey privateKey;

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && "--gen-keypair".equals(args[0])) {
            generateKeyPair();
            return;
        }
        loadPrivateKey();
        if (!Files.exists(Path.of(PAGE_FILE))) {
            throw new IllegalStateException("Missing " + PAGE_FILE + " next to LicenseIssuer.java");
        }
        int port = Integer.parseInt(System.getenv().getOrDefault("LICENSE_ISSUER_PORT", "8099"));
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/", LicenseIssuer::servePage);
        server.createContext("/api/issue", LicenseIssuer::handleIssue);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.start();
        System.out.println("License issuer started: http://127.0.0.1:" + port);
    }

    private static void generateKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(256);
        KeyPair pair = generator.generateKeyPair();
        String priv = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String pub = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
        Files.writeString(Path.of(PRIVATE_KEY_FILE), priv + "\n");
        Files.writeString(Path.of(PUBLIC_KEY_FILE), pub + "\n");
        System.out.println("Generated " + PRIVATE_KEY_FILE + " (KEEP PRIVATE) and " + PUBLIC_KEY_FILE);
        System.out.println("Public key for platform config:\n" + pub);
    }

    private static void loadPrivateKey() throws Exception {
        String encoded = System.getenv("PLM_LICENSE_PRIVATE_KEY");
        if (encoded == null || encoded.isBlank()) {
            Path file = Path.of(PRIVATE_KEY_FILE);
            if (!Files.exists(file)) {
                throw new IllegalStateException(
                        "\u672a\u627e\u5230\u79c1\u94a5\uff1a\u8bf7\u5148\u8fd0\u884c java LicenseIssuer.java --gen-keypair\uff0c\u6216\u8bbe\u7f6e PLM_LICENSE_PRIVATE_KEY");
            }
            encoded = Files.readString(file);
        }
        byte[] der = Base64.getDecoder().decode(encoded.replaceAll("\\s", ""));
        privateKey = KeyFactory.getInstance("EC").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private static void servePage(HttpExchange exchange) throws IOException {
        if (!"GET".equals(exchange.getRequestMethod())) {
            send(exchange, 405, "text/plain; charset=utf-8", "Method not allowed");
            return;
        }
        String page = Files.readString(Path.of(PAGE_FILE), StandardCharsets.UTF_8);
        send(exchange, 200, "text/html; charset=utf-8", page);
    }

    private static void handleIssue(HttpExchange exchange) throws IOException {
        try {
            Map<String, String> params = parseForm(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String tenantId = require(params, "tenantId", "\u79df\u6237\u6807\u8bc6");
            String productCode = require(params, "productCode", "\u4ea7\u54c1\u7801").toUpperCase();
            int seatCount = Integer.parseInt(params.get("seatCount"));
            if (seatCount <= 0) {
                throw new IllegalArgumentException("\u5e2d\u4f4d\u6570\u5fc5\u987b\u662f\u6b63\u6574\u6570");
            }

            String validFrom = dateOnly(params.get("validFrom"), false);
            String validUntil = dateOnly(params.get("validUntil"), true);
            String note = params.getOrDefault("note", "");

            String key = issue(productCode, seatCount, validFrom, validUntil, tenantId, note);
            String json = "{\"code\":200,\"data\":{\"licenseKey\":" + quote(key)
                    + ",\"tenantId\":" + quote(tenantId)
                    + ",\"productCode\":" + quote(productCode)
                    + ",\"seatCount\":" + seatCount
                    + ",\"validFrom\":" + quote(validFrom)
                    + ",\"validUntil\":" + quote(validUntil)
                    + ",\"note\":" + quote(note) + "}}";
            send(exchange, 200, "application/json; charset=utf-8", json);
        } catch (IllegalArgumentException e) {
            send(exchange, 400, "application/json; charset=utf-8",
                    "{\"code\":400,\"message\":" + quote(e.getMessage()) + "}");
        } catch (Exception e) {
            send(exchange, 500, "application/json; charset=utf-8",
                    "{\"code\":500,\"message\":" + quote("\u7b7e\u53d1\u5931\u8d25: " + e.getMessage()) + "}");
        }
    }

    /** Sign with the community private key. The platform cannot sign, only verify. */
    private static String issue(String productCode, int seatCount, String validFrom,
                                String validUntil, String tenantId, String note) throws Exception {
        StringBuilder json = new StringBuilder("{");
        json.append("\"productCode\":").append(quote(productCode)).append(',');
        json.append("\"seatCount\":").append(seatCount).append(',');
        json.append("\"validFrom\":").append(quote(validFrom)).append(',');
        json.append("\"validUntil\":").append(quote(validUntil)).append(',');
        json.append("\"tenantId\":").append(quote(tenantId));
        if (note != null && !note.isBlank()) json.append(",\"note\":").append(quote(note));
        json.append('}');

        byte[] payload = json.toString().getBytes(StandardCharsets.UTF_8);
        Signature signature = Signature.getInstance("SHA256withECDSA");
        signature.initSign(privateKey);
        signature.update(payload);
        return PREFIX + "." + urlBase64(payload) + "." + urlBase64(signature.sign());
    }

    private static String dateOnly(String value, boolean endOfDay) {
        if (value == null || value.isBlank()) return null;
        LocalDate date = LocalDate.parse(value.trim());
        return endOfDay ? date.atTime(23, 59, 59).toString() : date.atStartOfDay().toString();
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> params = new HashMap<>();
        for (String pair : body.split("&")) {
            int idx = pair.indexOf('=');
            if (idx <= 0) continue;
            params.put(java.net.URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8),
                    java.net.URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8));
        }
        return params;
    }

    private static String require(Map<String, String> params, String key, String label) {
        String value = params.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("\u8bf7\u586b\u5199" + label);
        }
        return value.trim();
    }

    private static String urlBase64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String quote(String value) {
        if (value == null) return "null";
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
                }
            }
        }
        return out.append('"').toString();
    }

    private static void send(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
