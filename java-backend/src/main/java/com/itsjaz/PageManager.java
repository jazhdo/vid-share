package com.itsjaz;

import java.io.IOException;
import java.io.InputStream;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;

import com.caoccao.javet.swc4j.Swc4j;
import com.caoccao.javet.swc4j.enums.Swc4jMediaType;
import com.caoccao.javet.swc4j.exceptions.Swc4jCoreException;
import com.caoccao.javet.swc4j.options.Swc4jTranspileOptions;
import com.itsjaz.DB.SQLStatement;

import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.json.JavalinJackson;
import io.javalin.json.JsonMapper;
import jakarta.servlet.http.HttpServletRequest;

@SuppressWarnings("CallToPrintStackTrace")
public class PageManager {
    private final Logger log = Global.log;
    private final Global global;
    private final JsonMapper mapper = new JavalinJackson();

    public PageManager(Global global) {
        this.global = global;
    }

    // Helper functions
    private String uppercaseFirst(String input) {
        return input.substring(0, 1).toUpperCase() + input.substring(1);
    }
    private void getPage(Context ctx, String pageName) {
        getPage(ctx, pageName, Map.of());
    }
    private void getPage(Context ctx, String pageName, Map<String, Object> pageContent) {
        // Profile pic logic
        HttpServletRequest request = ctx.req();
        String uid = Global.getCookieValue("uid", request.getCookies());
        log.info("Request UID: {}", uid);

        String pfp = uid != null ? uid : "default";
        ctx.contentType(ContentType.TEXT_HTML);
        if (Global.DEBUG) {
            try {
                ctx.result(global.thymeleaf.render("main.html", Map.of("pfp", pfp, "page", new Page(uppercaseFirst(pageName), pageName != "blank" ? global.thymeleaf.render(pageName + ".html", pageContent, ctx) : "")), ctx));
            } catch (Throwable ex) {
                ex.printStackTrace();
            }
        } else ctx.render("main.html", Map.of("pfp", pfp, "page", new Page(uppercaseFirst(pageName), global.thymeleaf.render(pageName + ".html", pageContent, ctx))));
    }
    public record Page(String name, String content) {};
    private void getErrorPage(Context ctx, HttpStatus status) {
        String header = "Error " + Integer.toString(status.getCode()) + " " + switch (status) {
            case HttpStatus.BAD_REQUEST -> "Bad Request";
            case HttpStatus.NOT_FOUND -> "Not Found";
            case HttpStatus.MISDIRECTED_REQUEST -> "Misdirected Request";
            case HttpStatus.INTERNAL_SERVER_ERROR -> "Internal Server Error";
            default -> "Unknown Error";
        };
        getPage(ctx, "error", Map.of("header", header));
    }
    private static String formatTimestamp(long timestamp) {
        return DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(timestamp));
    }

    // Homepage
    public record HomepageVideo(String id, String uid, String thumbnail, String title, String description, String timestamp, String displayname, String username) {}
    private record HomepageVideoOutput(String id, String uid, String thumbnail, String title, String description, long timestamp, String displayname, String username) {
        public HomepageVideo toHomepageVideo() {
            return new HomepageVideo(id, uid, thumbnail, title, description, PageManager.formatTimestamp(timestamp), displayname, username);
        }
    }
    public void getHome(Context ctx) {
        try {
            getPage(ctx, "home", Map.of("videos", Arrays.stream((HomepageVideoOutput[]) mapper.fromJsonString(DB.query("vid", BodyPublishers.ofString(
                "{\"sql\":\"SELECT v.id, v.thumbnail, v.title, v.description, v.timestamp, u.id AS uid, u.displayname, u.username FROM videos v JOIN users u ON v.uid = u.id ORDER BY v.rowid DESC LIMIT 50\",\"params\":[]}"
            ), BodyHandlers.ofString()).body(), HomepageVideoOutput[].class)).map(a -> a.toHomepageVideo()).toArray(HomepageVideo[]::new)));
        } catch (SQLException ex) {
            ex.printStackTrace();
            getErrorPage(ctx, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // All other pages
    public void getNormalPage(Context ctx, String page) {
        HttpServletRequest request = ctx.req();
        switch (page) {
            case "blank" -> {
                if (Global.DEBUG) getPage(ctx, "blank");
                else getErrorPage(ctx, HttpStatus.NOT_FOUND);
            }
            case "search" -> {
                String query = request.getParameter("q");

                if (query != null && query.trim().length() > 0) {
                    // If the search is for a username
                    if (query.startsWith("@")) {
                        try {
                            if (DB.executeFirst(new SQLStatement("SELECT id FROM users WHERE username = ?", query.substring(1))) != null) {
                                ctx.addHeader("Location", ctx.scheme() + "://" + ctx.host() + "/" + query);
                                ctx.status(HttpStatus.FOUND);
                                return;
                            }
                        } catch (SQLException ex) {
                            ex.printStackTrace();
                            log.warn("Username search error: {}", ex.getMessage());
                        } 
                    }

                    // Otherwise do a normal search
                    try {
                        List<SearchResult> searchResults = new ArrayList<>();
                        JSONArray results;
                        try {
                            results = new JSONArray(DB.query("db/search", BodyPublishers.ofString(query), BodyHandlers.ofString()).body());
                        } catch (JSONException ex) {
                            results = new JSONArray();
                        }
                        for (int i = 0; i < results.length(); i++) {
                            JSONObject result = results.getJSONObject(i);
                            searchResults.add(new SearchResult(
                                "/watch?v=" + result.getString("id"), result.getString("thumbnail"), result.getString("title"), result.getString("description"), result.getString("uid"),
                                result.getString("displayname"), result.getString("username"), result.getInt("views"), result.getInt("likes"), 0, formatTimestamp(result.getLong("timestamp"))
                            ));
                        }
                        getPage(ctx, "search", Map.of("results", searchResults, "search", new SearchData(query, searchResults.isEmpty())));
                    } catch (SQLException ex) {
                        ex.printStackTrace();
                        log.warn("Search Error: {}", ex.getMessage());
                        getErrorPage(ctx, HttpStatus.INTERNAL_SERVER_ERROR);
                    }
                } else getErrorPage(ctx, HttpStatus.BAD_REQUEST);
            }
            case "watch" -> {
                String videoID = request.getParameter("v");
                if (videoID != null && !videoID.isBlank()) {
                    log.info("Watching video: {}", videoID);
                    getPage(ctx, "watch", Map.of("id", videoID));
                } else getErrorPage(ctx, HttpStatus.NOT_FOUND);
            }
            case "make" -> getPage(ctx, global.checkAuth(request) ? page : "login", Map.of("redirect", "make"));
            case "profile" -> {
                if (global.checkAuth(request)) {
                    try {
                        String uid = Global.getCookieValue("uid", request.getCookies());
                        String displayName = "Error", username = "Error", bio = "Error fetching bio";
                        long timestamp = System.currentTimeMillis();
                        JSONObject result = DB.executeFirst(new SQLStatement("SELECT username, displayname, bio, timestamp FROM users WHERE id = ?", uid));
                        if (result != null) {
                            displayName = result.getString("displayname");
                            username = result.getString("username");
                            bio = result.getString("bio");
                            timestamp = result.getLong("timestamp");
                        }
                        getPage(ctx, "profile", Map.of("pfp", uid, "display", displayName, "username", username, "bio", bio, "timestamp", formatTimestamp(timestamp), "uid", uid));
                    } catch (SQLException ex) {
                        ex.printStackTrace();
                        getErrorPage(ctx, HttpStatus.INTERNAL_SERVER_ERROR);
                    }
                } else getPage(ctx, "login");
            }
            default -> {
                if (page.startsWith("@")) {
                    try {
                        JSONObject result = DB.executeFirst(new SQLStatement("SELECT id, displayname, bio, timestamp FROM users WHERE username = ?", page.substring(1)));
                        if (result != null)  getPage(ctx, "user", Map.of("uid", result.getString("id"), "username", page.substring(1), "displayname", result.getString("displayname"), "bio", result.getString("bio"), "join", formatTimestamp(result.getLong("timestamp"))));
                        else {
                            getErrorPage(ctx, HttpStatus.NOT_FOUND);
                            return;
                        }
                    } catch (SQLException ex) {
                        ex.printStackTrace();
                        getErrorPage(ctx, HttpStatus.INTERNAL_SERVER_ERROR);
                    }
                } else getErrorPage(ctx, HttpStatus.NOT_FOUND);
            }
        };
    }
    public record SearchResult(String link, String thumbnail, String title, String description, String uid, String displayname, String username, int views, int likes, int comments, String date) {};
    public record SearchData(String query, boolean empty) {};

    // Resource pages
    public void getJs(Context ctx, String page) {
        getRawFile(ctx, page + ".js", ContentType.TEXT_JS);
    }
    public void getCss(Context ctx, String page) {
        getRawFile(ctx, page + ".css", ContentType.TEXT_CSS);
    }
    public void getTs(Context ctx, String page) {
        getRawFile(ctx, page + ".ts", ContentType.TEXT_JS, code -> {
            try {
                return (new Swc4j().transpile(code, new Swc4jTranspileOptions().setSpecifier(URI.create("file://" + page + ".ts").toURL()).setMediaType(Swc4jMediaType.TypeScript))).getCode();
            } catch (Swc4jCoreException | MalformedURLException ex) {
                ex.printStackTrace();
                log.error("An error occurred while transpiling typescript2javascript. Error: {}", ex.getMessage());
                return code;
            }
        });
    }
    private void getRawFile(Context ctx, String fileName, ContentType contentType) {
        getRawFile(ctx, fileName, contentType, a -> a);
    }
    private void getRawFile(Context ctx, String fileName, ContentType contentType, Function<String, String> handler) {
        String fileContents = getFileContents(fileName);
        switch (fileContents) {
            case "404" -> ctx.status(HttpStatus.NOT_FOUND).contentType(ContentType.APPLICATION_JSON).result("{\"status\":\"404\",\"message\":\"The wanted file was not found.\"}");
            case "500" -> ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(ContentType.APPLICATION_JSON).result("{\"status\":\"500\",\"message\":\"There was an problem loading the file.\"}");
            default -> ctx.status(HttpStatus.OK).contentType(contentType).result(handler.apply(fileContents));
        };
    }
    private String getFileContents(String fileName) {
        if (Global.DEBUG) {
            try {
                Path path = Global.filePath.resolve(fileName);
                if (!Files.exists(path)) return "404";
                return Files.readString(path);
            } catch (IOException ex) {
                ex.printStackTrace();
                return "500";
            }
        } else {
            try (InputStream file = Global.classLoader.getResourceAsStream("templates/" + fileName)) {
                if (file == null) return "404";
                return new String(file.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                ex.printStackTrace();
                return "500";
            }
        }
    }
}
