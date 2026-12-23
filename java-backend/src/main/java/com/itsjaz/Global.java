package com.itsjaz;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.bytedeco.ffmpeg.global.avutil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templateresolver.AbstractConfigurableTemplateResolver;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.thymeleaf.templateresolver.FileTemplateResolver;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.rendering.template.JavalinThymeleaf;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

@SuppressWarnings("CallToPrintStackTrace")
public class Global {
    public static final Path root = Paths.get(""), filePath;
    public static final boolean DEBUG = getEnvOrElse("DEBUG", "false").equals("true");
    public static final byte[] defaultProfilePic;
    public static final Logger log = LoggerFactory.getLogger(Global.class);
    public static final ClassLoader classLoader = Global.class.getClassLoader();
    public JavalinThymeleaf thymeleaf;
    public static SecretKey jwtKey;

    /**
     * Gets a system environment variable or returns a default value if its null
     * 
     * @param name The name of the system environment variable
     * @param otherwise The value to default to
     * @return The value of the environment variable, or the defaulted to value
     */
    private static String getEnvOrElse(String name, String otherwise) {
        String env = System.getenv(name);
        return env == null ? otherwise : env;
    }

    static {
        // Get default PFP
        byte[] tempPFP;
        try {
            tempPFP = classLoader.getResourceAsStream("cat.png").readAllBytes();
        } catch (IOException ex) {
            ex.printStackTrace();
            log.error("Getting the default PFP failed. Error: {}", ex.getMessage());
            tempPFP = new byte[0];
        }
        defaultProfilePic = tempPFP;
        // Get jwt key
        jwtKey = Keys.hmacShaKeyFor(getSafeEnvironmentVar("JWT_KEY").getBytes(StandardCharsets.UTF_8));

        if (DEBUG) {
            log.info("DEBUG mode on.");
            filePath = root.resolve("src", "main", "resources", "templates");
        } else filePath = null;

        avutil.av_log_set_level(avutil.AV_LOG_ERROR);
    }

    // Startup
    public void main() {
        log.info("Starting initialization..");
        log.info("Setting up web server..");
        Javalin app = Javalin.create(config -> {
            // Request logger
            config.routes.before(ctx -> {
                HttpServletRequest req = ctx.req();
                log.info("{} request recieved from {} to {}.", req.getMethod(), req.getRemoteHost(), req.getRequestURI());
            });

            // Auth
            GeneralAPI generalAPI = new GeneralAPI(this);
            config.routes.post("/api/login", ctx -> generalAPI.verifyLogin(ctx, ctx.req()));
            config.routes.post("/api/signup", ctx -> generalAPI.createLogin(ctx, ctx.req(), ctx.res()));
            config.routes.post("/api/logout", ctx -> generalAPI.logout(ctx, ctx.req()));

            // Profile settings
            config.routes.post("/api/bio-display/{userid}", ctx -> generalAPI.setBioAndDisplay(ctx, ctx.pathParam("userid"), ctx.req()));
            
            // Video
            VideoAPI videoAPI = new VideoAPI(this);
            config.routes.get("/api/video/show/{video}", ctx -> videoAPI.getVideo(ctx, ctx.pathParam("video")));
            config.routes.post("/api/video/new", ctx -> videoAPI.uploadVideo(ctx, ctx.req()));

            // Profile pics
            ProfilePicAPI pfpAPI = new ProfilePicAPI(this);
            config.routes.get("/api/pfp/{userid}", ctx -> pfpAPI.getProfilePic(ctx, ctx.pathParam("userid")));
            config.routes.post("/api/pfp/{userid}", ctx -> pfpAPI.setProfilePic(ctx, ctx.pathParam("userid"), ctx.req()));

            // Thymeleaf
            AbstractConfigurableTemplateResolver resolver;
            if (DEBUG) {
                resolver = new FileTemplateResolver();
                resolver.setPrefix("src/main/resources/templates/");
                resolver.setCacheable(false);
            } else {
                resolver = new ClassLoaderTemplateResolver();
                resolver.setPrefix("templates/");
                resolver.setCacheable(true);
            }
            TemplateEngine templateEngine = new TemplateEngine();
            templateEngine.setTemplateResolver(resolver);
            thymeleaf = new JavalinThymeleaf(templateEngine);
            config.fileRenderer(thymeleaf);

            // Web pages
            PageManager pageManager = new PageManager(this);
            config.routes.get("/", ctx -> pageManager.getHome(ctx));
            config.routes.get("/{page}", ctx -> pageManager.getNormalPage(ctx, ctx.pathParam("page")));

            // Supplementary pages
            config.routes.get("/js/{page}", ctx -> pageManager.getJs(ctx, ctx.pathParam("page")));
            config.routes.get("/css/{page}", ctx -> pageManager.getCss(ctx, ctx.pathParam("page")));
            config.routes.get("/ts/{page}", ctx -> pageManager.getTs(ctx, ctx.pathParam("page")));
        });

        log.info("Finished setting up web server. Starting web server..");
        app.start("0.0.0.0", Integer.parseInt(getSafeEnvironmentVar("PORT")));
        log.info("Finished starting web server. Setting up database..");

        // Database tables
        try {
            DB.execute(
                // User tables
                "CREATE TABLE IF NOT EXISTS users (id TEXT NOT NULL UNIQUE, pfp BLOB, username TEXT NOT NULL UNIQUE COLLATE NOCASE, password TEXT NOT NULL, displayname TEXT COLLATE NOCASE, bio TEXT, followers INTEGER NOT NULL, timestamp INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)), PRIMARY KEY(id))",
                "CREATE TABLE IF NOT EXISTS followers (uid TEXT NOT NULL, followed TEXT NOT NULL COLLATE NOCASE, timestamp INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)))",

                // Video tables
                "CREATE TABLE IF NOT EXISTS videos (id TEXT NOT NULL UNIQUE, uid TEXT NOT NULL, thumbnail BLOB NOT NULL, title TEXT NOT NULL COLLATE NOCASE, description TEXT NOT NULL COLLATE NOCASE, views INTEGER NOT NULL, likes INTEGER NOT NULL, comments INTEGER NOT NULL, shares INTEGER NOT NULL, timestamp INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)), PRIMARY KEY(id))",
                "CREATE TABLE IF NOT EXISTS views (uid TEXT NOT NULL, video TEXT NOT NULL COLLATE NOCASE, timestamp INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)))",
                "CREATE TABLE IF NOT EXISTS likes (uid TEXT NOT NULL, video TEXT NOT NULL COLLATE NOCASE, first_liked INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)), last_liked INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)), UNIQUE (uid, video))",
                "CREATE TABLE IF NOT EXISTS shares (uid TEXT NOT NULL, video TEXT NOT NULL COLLATE NOCASE, timestamp INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)))",
                "CREATE TABLE IF NOT EXISTS shared (uid TEXT NOT NULL, video TEXT NOT NULL COLLATE NOCASE, sender TEXT NOT NULL, timestamp INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)))",
                "CREATE TABLE IF NOT EXISTS comments (id TEXT NOT NULL UNIQUE, uid TEXT NOT NULL, likes INTEGER NOT NULL, video TEXT NOT NULL COLLATE NOCASE, parent TEXT COLLATE NOCASE, timestamp INTEGER NOT NULL DEFAULT (CAST(unixepoch('subsec') * 1000 AS INTEGER)), PRIMARY KEY(id))",

                // Search
                "CREATE VIRTUAL TABLE IF NOT EXISTS videos_search USING fts5(title, description, tokenize='porter unicode61')",
                "DELETE FROM videos_search",
                "INSERT INTO videos_search (rowid, title, description) SELECT rowid, title, description FROM videos"
            );
        } catch (SQLException ex) {
            ex.printStackTrace();
            log.error("Creating the database tables failed. Error: {}", ex.getMessage());
        }
        log.info("Finished setting up database. Initialization completed.");
    }

    /**
     * Returns the requested env value under that key or stops the process
     * 
     * @param name The env key to get
     * @return The env value or null if this function some how returns after the system has exited
     */
    public static String getSafeEnvironmentVar(String name) {
        String env = System.getenv(name);
        if (env == null) {
            log.error("Invalid " + name + " environment variable. Shutting down for safety reasons..");
            System.exit(404);
        }
        return env;
    }

    /**
     * Gets the value of a cookie given its key from a array of cookies
     * 
     * @param key The key to search for
     * @param cookies The array of cookies to look in
     * @return The value of the cookie, or null if not found
     */
    public static String getCookieValue(String key, Cookie[] cookies) {
        // Null check
        if (cookies == null) return null;
        return Arrays.stream(cookies).filter(cookie -> cookie.getName().equals(key)).findFirst().map(cookie -> cookie.getValue()).orElse(null);
    }

    public boolean checkAuth(HttpServletRequest request) {
        return checkAuth(request, null);
    }
    /**
     * Checks the auth state of a request
     * 
     * @param request The request to check for
     * @param verifyUID The UID to check (or null to not check)
     * @return Whether or not the request is logged in
     */
    public boolean checkAuth(HttpServletRequest request, String verifyUID) {
        // Check for the existence of the header
        Cookie[] cookies = request.getCookies();
        String UID = getCookieValue("uid", cookies), token = getCookieValue("token", cookies);
        if (UID == null || token == null) return false;

        // Get token payload
        Claims payload;
        try {
            payload = Jwts.parser().verifyWith(jwtKey).build().parseSignedClaims(token).getPayload();
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }

        // Check that the token is for this user and return true for right auth
        return (verifyUID == null || verifyUID.equals(UID)) && payload.getSubject().equals(UID);
    }

    // Gemini generated id generator
    private static final SecureRandom random = new SecureRandom();
    public static String newID() {
        long msb = (System.currentTimeMillis() & 0xFFFFFFFFFFFFL) << 16;
        msb |= random.nextLong() & 0xFFFL;
        msb = (msb & 0xFFFFFFFFFFFF0FFFL) | (0x7L << 12);
        long lsb = random.nextLong();
        lsb = (lsb & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
        return new UUID(msb, lsb).toString();
    }

    // Helper for status responses
    public static void res(Context ctx, HttpStatus status) {
        ctx.status(status);
    }
}
