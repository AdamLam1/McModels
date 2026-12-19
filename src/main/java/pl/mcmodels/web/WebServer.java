package pl.mcmodels.web;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.profile.PlayerTextures;
import pl.mcmodels.McModelsPlugin;
import pl.mcmodels.catalog.BbmodelImporter;
import pl.mcmodels.catalog.CatalogManager;
import pl.mcmodels.catalog.CatalogModel;
import pl.mcmodels.catalog.ModelSpec;
import pl.mcmodels.catalog.Skin;
import pl.mcmodels.config.Settings;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/** Wbudowany serwer HTTP: strona wgrywania, API, skiny, paczka zasobow. */
public final class WebServer {
    private final McModelsPlugin plugin;
    private final Settings settings;
    private final CatalogManager catalog;
    private HttpServer server;
    private ExecutorService executor;
    private String baseUrl;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Token> tokens = new ConcurrentHashMap<>();
    private volatile byte[] uploadPage;

    private record Token(UUID uuid, String name, long expiresAt, boolean admin) {}

    public WebServer(McModelsPlugin plugin, Settings settings, CatalogManager catalog) {
        this.plugin = plugin;
        this.settings = settings;
        this.catalog = catalog;
    }

    public boolean isRunning() {
        return server != null;
    }

    public String baseUrl() {
        if (settings.publicUrl != null && !settings.publicUrl.isEmpty()) return settings.publicUrl;
        return baseUrl;
    }

    public void start() throws IOException {
        byte[] page = null;
        try (InputStream in = plugin.getResource("web/upload.html")) {
            if (in != null) page = in.readAllBytes();
        }
        uploadPage = page == null ? "<h1>McModels</h1>".getBytes(StandardCharsets.UTF_8) : page;

        server = HttpServer.create(new InetSocketAddress(settings.webHost, settings.webPort), 64);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", this::handle);
        server.start();
        String host;
        if (settings.publicUrl != null && !settings.publicUrl.isEmpty()) {
            host = settings.publicUrl;
        } else {
            host = "http://" + detectAddress() + ":" + settings.webPort;
        }
        baseUrl = host;
        plugin.getLogger().info("Serwer HTTP dziala pod adresem " + host);
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    private String detectAddress() {
        try {
            Enumeration<NetworkInterface> nics = NetworkInterface.getNetworkInterfaces();
            while (nics.hasMoreElements()) {
                NetworkInterface nic = nics.nextElement();
                if (!nic.isUp() || nic.isLoopback() || nic.isVirtual()) continue;
                Enumeration<InetAddress> addrs = nic.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    /** Tworzy token i zwraca pelny adres strony wgrywania dla gracza. */
    public String createUploadLink(Player player) {
        long now = System.currentTimeMillis();
        tokens.entrySet().removeIf(e -> e.getValue().expiresAt < now);
        byte[] b = new byte[24];
        random.nextBytes(b);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(b);
        tokens.put(token, new Token(player.getUniqueId(), player.getName(), now + settings.tokenMinutes * 60_000L, player.hasPermission("mcmodels.admin")));
        // sprzataj stare tokeny tego gracza (zostaw maksymalnie 3 aktywne)
        List<Map.Entry<String, Token>> own = new ArrayList<>();
        for (Map.Entry<String, Token> e : tokens.entrySet()) {
            if (e.getValue().uuid.equals(player.getUniqueId())) own.add(e);
        }
        if (own.size() > 3) {
            own.sort((a, c) -> Long.compare(a.getValue().expiresAt, c.getValue().expiresAt));
            for (int i = 0; i < own.size() - 3; i++) tokens.remove(own.get(i).getKey());
        }
        return baseUrl() + "/upload?token=" + token;
    }

    private Token validateToken(String token) {
        if (token == null || token.isEmpty()) return null;
        Token t = tokens.get(token);
        if (t == null) return null;
        if (t.expiresAt < System.currentTimeMillis()) {
            tokens.remove(token);
            return null;
        }
        return t;
    }

    // ------------------------------------------------------------ HTTP

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            String method = ex.getRequestMethod();
            if (path.equals("/") && method.equals("GET")) {
                redirect(ex, "/upload");
            } else if (path.equals("/upload") && method.equals("GET")) {
                send(ex, 200, "text/html; charset=utf-8", uploadPage);
            } else if (path.equals("/pack.zip") && method.equals("GET")) {
                send(ex, 200, "application/zip", catalog.packBytes());
            } else if (path.startsWith("/skins/") && method.equals("GET")) {
                String file = path.substring("/skins/".length());
                if (file.endsWith(".png") && file.indexOf('/') < 0 && file.indexOf('\\') < 0) {
                    Skin s = catalog.skin(file.substring(0, file.length() - 4));
                    if (s != null) {
                        send(ex, 200, "image/png", s.png);
                        return;
                    }
                }
                sendJson(ex, 404, error("Nie znaleziono skorki."));
            } else if (path.equals("/api/session") && method.equals("GET")) {
                apiSession(ex);
            } else if (path.equals("/api/upload") && method.equals("POST")) {
                apiUpload(ex);
            } else if (path.equals("/api/delete") && method.equals("POST")) {
                apiDelete(ex);
            } else {
                sendJson(ex, 404, error("Nie znaleziono."));
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Blad HTTP: " + e);
            try {
                sendJson(ex, 500, error("Blad serwera."));
            } catch (Exception ignored) {
            }
        } finally {
            ex.close();
        }
    }

    private void apiSession(HttpExchange ex) throws IOException {
        String tokenStr = queryParam(ex.getRequestURI(), "token");
        Token token = validateToken(tokenStr);
        if (token == null) {
            sendJson(ex, 401, error("Link wygasl lub jest nieprawidlowy. Uzyj ponownie /models, aby otrzymac nowy link."));
            return;
        }
        try {
            JsonObject res = onMain(() -> {
                JsonObject o = new JsonObject();
                o.addProperty("ok", true);
                o.addProperty("player", token.name);
                o.addProperty("remainingSeconds", Math.max(0, (token.expiresAt - System.currentTimeMillis()) / 1000));
                o.addProperty("maxUploadMb", settings.maxUploadMb);
                o.addProperty("canShare", token.admin);
                JsonObject limits = new JsonObject();
                limits.addProperty("modelsUsed", catalog.countModels(token.uuid));
                limits.addProperty("modelsMax", settings.maxModelsPerPlayer);
                limits.addProperty("skinsUsed", catalog.countSkins(token.uuid));
                limits.addProperty("skinsMax", settings.maxSkinsPerPlayer);
                o.add("limits", limits);
                JsonArray skins = new JsonArray();
                for (Skin s : catalog.allSkins()) {
                    if (!s.isUploaded() || !token.uuid.equals(s.author)) continue;
                    JsonObject so = new JsonObject();
                    so.addProperty("id", s.id);
                    so.addProperty("name", s.name);
                    so.addProperty("model", s.model.name());
                    so.addProperty("shared", s.owner == null);
                    skins.add(so);
                }
                JsonArray models = new JsonArray();
                for (CatalogModel m : catalog.allModels()) {
                    if (!m.isUploaded() || !token.uuid.equals(m.author)) continue;
                    JsonObject mo = new JsonObject();
                    mo.addProperty("id", m.id);
                    mo.addProperty("name", m.name);
                    mo.addProperty("shared", m.owner == null);
                    mo.addProperty("parts", m.spec.parts.size());
                    mo.addProperty("cubes", countCubes(m.spec));
                    models.add(mo);
                }
                o.add("skins", skins);
                o.add("models", models);
                return o;
            });
            sendJson(ex, 200, res);
        } catch (TokenExpired e) {
            sendJson(ex, 401, error("Link wygasl."));
        } catch (Exception e) {
            sendJson(ex, 500, error(msg(e, "Blad serwera.")));
        }
    }

    private static int countCubes(ModelSpec spec) {
        int n = 0;
        for (ModelSpec.Part p : spec.parts) n += p.cubes.size();
        return n;
    }

    private void apiUpload(HttpExchange ex) throws IOException {
        long maxBytes = (long) settings.maxUploadMb * 1024 * 1024;
        String body = readBody(ex, maxBytes * 2 + 65536);
        if (body == null) {
            sendJson(ex, 413, error("Plik jest za duzy (limit " + settings.maxUploadMb + " MB)."));
            return;
        }
        JsonObject req = parseJson(body);
        if (req == null) {
            sendJson(ex, 400, error("Nieprawidlowe zadanie."));
            return;
        }
        String tokenStr = str(req, "token");
        Token token = validateToken(tokenStr);
        if (token == null) {
            sendJson(ex, 401, error("Link wygasl lub jest nieprawidlowy. Uzyj ponownie /models, aby otrzymac nowy link."));
            return;
        }
        String kind = str(req, "kind");
        String name = str(req, "name");
        String description = str(req, "description");
        String dataStr = str(req, "data");
        boolean shared = token.admin && req.has("shared") && req.get("shared").isJsonPrimitive() && req.get("shared").getAsBoolean();
        if (kind == null || dataStr == null) {
            sendJson(ex, 400, error("Brak danych pliku."));
            return;
        }
        byte[] data;
        try {
            data = Base64.getMimeDecoder().decode(dataStr);
        } catch (Exception e) {
            sendJson(ex, 400, error("Nie mozna odkodowac pliku."));
            return;
        }
        if (data.length == 0) {
            sendJson(ex, 400, error("Plik jest pusty."));
            return;
        }
        if (data.length > maxBytes) {
            sendJson(ex, 413, error("Plik jest za duzy (limit " + settings.maxUploadMb + " MB)."));
            return;
        }

        try {
            JsonObject res;
            if ("skin".equals(kind)) {
                PlayerTextures.SkinModel skinModel = "SLIM".equalsIgnoreCase(str(req, "skinModel")) ? PlayerTextures.SkinModel.SLIM : PlayerTextures.SkinModel.CLASSIC;
                res = onMain(() -> {
                    Skin s = catalog.addCustomSkin(token.uuid, token.name, name, description, data, skinModel, shared);
                    Player online = Bukkit.getPlayer(token.uuid);
                    if (online != null && online.isOnline()) {
                        catalog.selectSkin(token.uuid, online.getName(), s.id);
                        plugin.applyAppearance(online);
                        if (!online.hasResourcePack()) plugin.sendResourcePack(online, true, false);
                        plugin.refreshMenus();
                        plugin.notifyPlayer(online, "<green>Wgrano i wybrano skorke:</green> <white>" + pl.mcmodels.util.Msg.safe(s.name) + "</white>");
                    }
                    JsonObject o = ok();
                    o.addProperty("id", s.id);
                    o.addProperty("name", s.name);
                    o.addProperty("message", "Wgrano i wybrano skorke!");
                    return o;
                });
            } else if ("model".equals(kind)) {
                String text = new String(data, StandardCharsets.UTF_8);
                ModelSpec spec;
                try {
                    spec = BbmodelImporter.importBbmodel(text);
                } catch (IllegalArgumentException e) {
                    sendJson(ex, 400, error(e.getMessage()));
                    return;
                }
                res = onMain(() -> {
                    CatalogModel m = catalog.addCustomModel(token.uuid, token.name, name, description, spec, shared);
                    Player online = Bukkit.getPlayer(token.uuid);
                    if (online != null && online.isOnline()) {
                        catalog.selectModel(token.uuid, online.getName(), m.id);
                        plugin.applyAppearance(online);
                        if (!online.hasResourcePack()) plugin.sendResourcePack(online, true, false);
                        plugin.refreshMenus();
                        plugin.notifyPlayer(online, "<green>Wgrano i wybrano model 3D:</green> <white>" + pl.mcmodels.util.Msg.safe(m.name) + "</white>");
                    }
                    JsonObject o = ok();
                    o.addProperty("id", m.id);
                    o.addProperty("name", m.name);
                    o.addProperty("message", "Wgrano i wybrano model 3D!");
                    return o;
                });
            } else {
                sendJson(ex, 400, error("Nieznany typ pliku."));
                return;
            }
            sendJson(ex, 200, res);
        } catch (TokenExpired e) {
            sendJson(ex, 401, error("Link wygasl."));
        } catch (IllegalArgumentException e) {
            sendJson(ex, 400, error(e.getMessage() == null ? "Nieprawidlowy plik." : e.getMessage()));
        } catch (Exception e) {
            plugin.getLogger().warning("Blad wgrywania: " + e);
            sendJson(ex, 500, error("Nie udalo sie zapisac pliku na serwerze."));
        }
    }

    private void apiDelete(HttpExchange ex) throws IOException {
        String body = readBody(ex, 65536);
        JsonObject req = parseJson(body == null ? "" : body);
        if (req == null) {
            sendJson(ex, 400, error("Nieprawidlowe zadanie."));
            return;
        }
        Token token = validateToken(str(req, "token"));
        if (token == null) {
            sendJson(ex, 401, error("Link wygasl lub jest nieprawidlowy."));
            return;
        }
        String kind = str(req, "kind");
        String id = str(req, "id");
        if (kind == null || id == null) {
            sendJson(ex, 400, error("Brak danych."));
            return;
        }
        try {
            boolean removed = onMain(() -> {
                boolean ok = "skin".equals(kind)
                        ? catalog.deleteCustomSkin(token.uuid, token.admin, id)
                        : "model".equals(kind) && catalog.deleteCustomModel(token.uuid, token.admin, id);
                if (ok) plugin.refreshMenus();
                return ok;
            });
            if (!removed) {
                sendJson(ex, 404, error("Nie znaleziono elementu do usuniecia."));
                return;
            }
            sendJson(ex, 200, ok());
        } catch (Exception e) {
            sendJson(ex, 500, error(msg(e, "Nie udalo sie usunac.")));
        }
    }

    // ------------------------------------------------------------ pomocnicze

    private static final class TokenExpired extends RuntimeException {}

    private <T> T onMain(Supplier<T> supplier) throws Exception {
        if (Bukkit.isPrimaryThread()) return supplier.get();
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    future.complete(supplier.get());
                } catch (Throwable t) {
                    future.completeExceptionally(t);
                }
            });
        } catch (Exception e) {
            throw new IllegalStateException("Serwer jest wylaczany.");
        }
        try {
            return future.get(20, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception ex) throw ex;
            throw new RuntimeException(cause);
        }
    }

    private static String msg(Throwable t, String def) {
        return t.getMessage() == null ? def : t.getMessage();
    }

    private static String readBody(HttpExchange ex, long limit) throws IOException {
        try (InputStream in = ex.getRequestBody()) {
            byte[] buf = in.readNBytes((int) Math.min(limit + 1, Integer.MAX_VALUE));
            if (buf.length > limit) return null;
            return new String(buf, StandardCharsets.UTF_8);
        }
    }

    private static JsonObject parseJson(String s) {
        try {
            JsonElement el = JsonParser.parseString(s);
            return el.isJsonObject() ? el.getAsJsonObject() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && !o.get(key).isJsonNull() ? o.get(key).getAsString() : null;
    }

    private static String queryParam(URI uri, String key) {
        String q = uri.getRawQuery();
        if (q == null) return null;
        for (String part : q.split("&")) {
            int i = part.indexOf('=');
            if (i > 0 && part.substring(0, i).equals(key)) {
                try {
                    return URLDecoder.decode(part.substring(i + 1), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    return null;
                }
            }
        }
        return null;
    }

    private static JsonObject ok() {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        return o;
    }

    private static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", message);
        return o;
    }

    private static void sendJson(HttpExchange ex, int status, JsonObject obj) throws IOException {
        send(ex, status, "application/json; charset=utf-8", obj.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void redirect(HttpExchange ex, String location) throws IOException {
        ex.getResponseHeaders().set("Location", location);
        ex.sendResponseHeaders(302, -1);
    }

    private static void send(HttpExchange ex, int status, String contentType, byte[] data) throws IOException {
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        if (contentType.equals("application/zip") || contentType.contains("text/html") || contentType.contains("json")) {
            ex.getResponseHeaders().set("Cache-Control", "no-store");
        } else {
            ex.getResponseHeaders().set("Cache-Control", "public, max-age=86400");
        }
        ex.sendResponseHeaders(status, data.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(data);
        }
    }
}
