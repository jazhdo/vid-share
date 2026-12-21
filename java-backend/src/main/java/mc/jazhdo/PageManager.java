package mc.jazhdo;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import jakarta.servlet.http.HttpServletRequest;
import mc.jazhdo.DB.SQLStatement;

@SuppressWarnings("CallToPrintStackTrace")
public class PageManager {
    private final Logger log = Global.log;
    private final ClassLoaderTemplateResolver resolver;
    private final TemplateEngine templateEngine = new TemplateEngine();
    private final Global global;

    public PageManager(Global global) {
        this.global = global;
        resolver = new ClassLoaderTemplateResolver(Global.classLoader);
        resolver.setPrefix("template/");
        templateEngine.setTemplateResolver(resolver);
    }

    // Helper functions
    private String uppercaseFirst(String input) {
        return input.substring(0, 1).toUpperCase() + input.substring(1);
    }
    private void getPage(Context ctx, String pageName) {
        getPage(ctx, pageName, new org.thymeleaf.context.Context());
    }
    private void getPage(Context ctx, String pageName, org.thymeleaf.context.Context pageContent) {
        // Profile pic logic
        HttpServletRequest request = ctx.req();
        String uid = Global.getCookieValue("uid", request.getCookies());
        log.info("Request UID: {}", uid);

        ctx.contentType(ContentType.TEXT_HTML).render("main.html", Map.of("pfp", uid != null ? uid : "default", "page", new Page(uppercaseFirst(pageName), templateEngine.process(pageName + ".html", pageContent))));
    }
    public record Page(String name, String content) {};
    private void getErrorPage(Context ctx, HttpStatus status) {
        org.thymeleaf.context.Context pageContext = new org.thymeleaf.context.Context();
        String header = "Error " + Integer.toString(status.getCode()) + " " + switch (status) {
            case HttpStatus.BAD_REQUEST -> "Bad Request";
            case HttpStatus.NOT_FOUND -> "Not Found";
            case HttpStatus.MISDIRECTED_REQUEST -> "Misdirected Request";
            case HttpStatus.INTERNAL_SERVER_ERROR -> "Internal Server Error";
            default -> "Unknown Error";
        };
        pageContext.setVariable("header", header);
        getPage(ctx, "error", pageContext);
    }
    private String formatTimestamp(long timestamp) {
        return DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(timestamp));
    }

    // Homepage
    public void getHome(Context ctx) {
        org.thymeleaf.context.Context context = new org.thymeleaf.context.Context();
        try {
            JSONArray results = DB.execute("SELECT v.id, v.thumbnail, v.title, v.description, v.timestamp, u.id AS uid, u.displayname, u.username FROM videos v JOIN users u ON v.uid = u.id ORDER BY v.rowid DESC LIMIT 50");
            List<HomepageVideo> videos = new ArrayList<>();
            for (int i = 0; i < results.length(); i++) {
                JSONObject result = results.getJSONObject(i);
                videos.add(new HomepageVideo(
                    "/watch?v=" + result.getString("id"), result.getString("thumbnail"), result.getString("title"), result.getString("description"),
                    "Uploaded " + formatTimestamp(result.getLong("timestamp")), result.getString("uid"), result.getString("displayname"), result.getString("username")
                ));
            }
            context.setVariable("videos", videos);
        } catch (SQLException ex) {
            ex.printStackTrace();
            getErrorPage(ctx, HttpStatus.INTERNAL_SERVER_ERROR);
            return;
        }
        getPage(ctx, "home", context);
    }
    public record HomepageVideo(String link, String thumbnail, String title, String description, String date, String uid, String displayname, String username) {}

    // All other pages
    public void getNormalPage(Context ctx, String page) {
        HttpServletRequest request = ctx.req();
        switch (page) {
            case "search" -> {
                String query = request.getParameter("q");

                if (query != null) {
                    List<SearchResult> searchResults = new ArrayList<>();
                    try {
                        JSONArray results = new JSONArray(DB.query("db/search", BodyPublishers.ofString(query), BodyHandlers.ofString()).body());
                        for (int i = 0; i < results.length(); i++) {
                            JSONObject result = results.getJSONObject(i);
                            searchResults.add(new SearchResult(
                                "/watch?v=" + result.getString("id"), result.getString("thumbnail"), result.getString("title"), result.getString("description"), result.getString("uid"),
                                result.getString("displayname"), result.getString("username"), result.getInt("views"), result.getInt("likes"), 0, formatTimestamp(result.getLong("timestamp"))
                            ));
                        }
                    } catch (SQLException ex) {
                        ex.printStackTrace();
                        log.warn("Search Error: {}", ex.getMessage());
                        getErrorPage(ctx, HttpStatus.INTERNAL_SERVER_ERROR);
                        return;
                    }
                    org.thymeleaf.context.Context context = new org.thymeleaf.context.Context();
                    context.setVariable("results", searchResults);
                    context.setVariable("search", new SearchData(query, searchResults.isEmpty()));
                    getPage(ctx, "search", context);
                } else getErrorPage(ctx, HttpStatus.BAD_REQUEST);
            }
            case "login" -> getPage(ctx, page, new org.thymeleaf.context.Context());
            case "watch" -> {
                org.thymeleaf.context.Context context = new org.thymeleaf.context.Context();
                String videoID = request.getParameter("v");
                log.info("Watching video: {}", videoID);
                context.setVariable("id", videoID);
                getPage(ctx, "watch", context);
            }
            case "make" -> getPage(ctx, global.checkAuth(request) ? page : "login");
            case "profile" -> {
                if (global.checkAuth(request)) {
                    org.thymeleaf.context.Context context = new org.thymeleaf.context.Context();
                    String uid = Global.getCookieValue("uid", request.getCookies());
                    context.setVariable("pfp", uid);

                    // Get user info
                    String displayName = "Error", username = "Error", bio = "Error fetching bio";
                    long timestamp = System.currentTimeMillis();
                    try {
                        JSONArray results = DB.execute(new SQLStatement("SELECT username, displayname, bio, timestamp FROM users WHERE id = ?", uid));
                        if (!results.isEmpty()) {
                            JSONObject result = results.getJSONObject(0);
                            displayName = result.getString("displayname");
                            username = result.getString("username");
                            bio = result.getString("bio");
                            timestamp = result.getLong("timestamp");
                        }
                    } catch (SQLException ex) {
                        ex.printStackTrace();
                    }
                    context.setVariable("display", displayName);
                    context.setVariable("username", username);
                    context.setVariable("bio", bio);
                    context.setVariable("timestamp", formatTimestamp(timestamp));
                    context.setVariable("uid", uid);
                    getPage(ctx, "profile", context);
                } else getPage(ctx, "login");
            }
            default -> {
                if (page.startsWith("@")) {
                    org.thymeleaf.context.Context pageContext = new org.thymeleaf.context.Context();

                    try {
                        JSONObject result = DB.executeFirst(new SQLStatement("SELECT id, displayname, bio, timestamp FROM users WHERE username = ?", page.substring(1)));
                        if (result != null) {
                            pageContext.setVariable("uid", result.getString("id"));
                            pageContext.setVariable("username", page.substring(1));
                            pageContext.setVariable("displayname", result.getString("displayname"));
                            pageContext.setVariable("bio", result.getString("bio"));
                            pageContext.setVariable("join", formatTimestamp(result.getLong("timestamp")));
                        } else {
                            getErrorPage(ctx, HttpStatus.NOT_FOUND);
                            return;
                        }
                    } catch (SQLException ex) {
                        ex.printStackTrace();
                    }

                    // pageContext.setVariable("user", )
                    getPage(ctx, "user", pageContext);
                } else getErrorPage(ctx, HttpStatus.NOT_FOUND);
            }
        };
    }
    public record SearchResult(String link, String thumbnail, String title, String description, String uid, String displayname, String username, int views, int likes, int comments, String date) {};
    public record SearchData(String query, boolean empty) {};

    // Resource pages
    // @PathVariable String page
    public void getJs(Context ctx, String page) {
        getRawFile(ctx, page + ".js", ContentType.TEXT_JS);
    }
    public void getCss(Context ctx, String page) {
        getRawFile(ctx, page + ".css", ContentType.TEXT_CSS);
    }
    private void getRawFile(Context ctx, String fileName, ContentType contentType) {
        String fileContents = getFileContents(fileName);
        switch (fileContents) {
            case "404" -> ctx.status(404).contentType(ContentType.APPLICATION_JSON).result("{\"status\":\"404\",\"message\":\"The wanted file was not found.\"}");
            case "500" -> ctx.status(500).contentType(ContentType.APPLICATION_JSON).result("{\"status\":\"500\",\"message\":\"There was an problem loading the file.\"}");
            default -> ctx.status(200).contentType(contentType).result(fileContents);
        };
    }
    private String getFileContents(String fileName) {
        try (InputStream file = Global.classLoader.getResourceAsStream(fileName)) {
            if (file == null) return "404";
            return new String(file.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "502";
        }
    }
}
