package com.itsjaz;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Date;

import org.json.JSONArray;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import com.itsjaz.DB.SQLStatement;

import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.Cookie;
import io.javalin.http.HttpStatus;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@SuppressWarnings("CallToPrintStackTrace")
public class GeneralAPI {
    private static final Logger log = Global.log;
    private final Global global;
    private static final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public GeneralAPI(Global global) {
        this.global = global;
    }

    private String uppercaseFirst(String input) {
        return input.substring(0, 1).toUpperCase() + input.substring(1);
    }

    // Auth endpoints
    public void verifyLogin(Context ctx, HttpServletRequest request) {
        if (request.getContentType() != ContentType.APPLICATION_JSON.getMimeType()) {
            ctx.status(HttpStatus.BAD_REQUEST);
            return;
        }
        AuthRequest authRequest = ctx.bodyAsClass(AuthRequest.class);
        try {
            JSONArray results = DB.execute(new SQLStatement("SELECT id, password FROM users WHERE username = ?", authRequest.username()));
            if (results.length() > 0) {
                JSONObject result = results.getJSONObject(0);
                String id = result.getString("id");
                if (encoder.matches(authRequest.password(), result.getString("password"))) {
                    Cookie tokenCookie = new Cookie("token", Jwts.builder().subject(id).issuedAt(new Date()).expiration(Date.from(new Date().toInstant().plus(Duration.ofHours(24)))).signWith(Global.jwtKey).compact());
                    tokenCookie.setHttpOnly(true);
                    tokenCookie.setPath("/");
                    ctx.cookie(tokenCookie);

                    Cookie UIDCookie = new Cookie("uid", id);
                    UIDCookie.setPath("/");
                    ctx.cookie(UIDCookie);
                    
                    ctx.status(HttpStatus.OK);
                } else ctx.status(HttpStatus.UNAUTHORIZED);
            } else ctx.status(HttpStatus.NOT_FOUND);
        } catch (SQLException ex) {
            ex.printStackTrace();
            log.warn("Checking the login for user with username {} and password {} failed. Error: {}", new Object[]{authRequest.username(), authRequest.password(), ex.getMessage()});
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
    public record AuthRequest(String username, String password) {}
    public void createLogin(Context ctx, HttpServletRequest request, HttpServletResponse response) {
        try {
            SignupRequest signupRequest = ctx.bodyAsClass(SignupRequest.class);
            String uid = Global.newID();
            int rows = DB.executeUpdate(new SQLStatement(
                "INSERT INTO users (id, pfp, username, password, displayname, bio, followers) VALUES (?, ?, ?, ?, ?, ?, ?)",
                uid, JSONObject.NULL, signupRequest.username(), encoder.encode(signupRequest.password()), uppercaseFirst(signupRequest.username()), "Hello, I'm a new user!", 0
            ));
            if (rows == 0) ctx.status(HttpStatus.UNAUTHORIZED);
            else {
                // Token cookie
                Cookie tokenCookie = new Cookie("token", Jwts.builder().subject(uid).issuedAt(new Date()).expiration(Date.from(new Date().toInstant().plus(Duration.ofHours(24)))).signWith(Global.jwtKey).compact());
                tokenCookie.setHttpOnly(true);
                tokenCookie.setPath("/");
                ctx.cookie(tokenCookie);

                // User ID cookie
                Cookie UIDCookie = new Cookie("uid", uid);
                UIDCookie.setPath("/");
                ctx.cookie(UIDCookie);

                ctx.status(HttpStatus.OK);
            }
        } catch (SQLException ex) {
            ex.printStackTrace();
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
    public record SignupRequest(String username, String password) {}
    public void logout(Context ctx, HttpServletRequest request) {
        ctx.removeCookie("uid");
        ctx.removeCookie("token");
        ctx.status(HttpStatus.OK);
    }

    // Set Bio & Display Name endpoints
    public record BioAndDisplay(String bio, String display) {}
    public void setBioAndDisplay(Context ctx, String userid, HttpServletRequest request) {
        if (global.checkAuth(request, userid)) {
            try {
                BioAndDisplay bioAndDisplay = ctx.bodyAsClass(BioAndDisplay.class);
                if (DB.executeUpdate(new SQLStatement("UPDATE users SET bio = ?, displayname = ? WHERE id = ?", bioAndDisplay.bio(), bioAndDisplay.display(), userid)) == 0) ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
                else ctx.status(HttpStatus.OK);
            } catch (SQLException ex) {
                ex.printStackTrace();
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }

    // View endpoint
    // @PostMapping(path = "/api/views/{video}")
    public void postView(Context ctx, String video, HttpServletRequest request) {
        if (global.checkAuth(request)) {
            try {
                DB.execute(
                    new SQLStatement("INSERT INTO views (uid, video) VALUES (?, ?)", ctx.cookie("uid"), video),
                    new SQLStatement("UPDATE videos SET views = (SELECT COUNT(DISTINCT uid) FROM views WHERE video = videos.id) WHERE id = ?", video)
                );
            } catch (SQLException ex) {
                ex.printStackTrace();
            }

            ctx.status(HttpStatus.OK);
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }

    // Likes endpoint
    // @PostMapping(path = "/api/likes/{video}")
    public void postLike(Context ctx, String video, HttpServletRequest request) {
        if (global.checkAuth(request)) {
            boolean liked = Boolean.parseBoolean(ctx.body().trim());
            try {
                if (liked) {
                    DB.execute(
                        new SQLStatement("INSERT INTO likes (uid, video) VALUES (?, ?) ON CONFLICT(uid, video) DO UPDATE SET last_liked = excluded.last_liked", ctx.cookie("uid"), video),
                        new SQLStatement("UPDATE videos SET likes = (SELECT COUNT(*) FROM likes WHERE video = videos.id) WHERE id = ?", video)
                    );
                } else {
                    DB.execute(
                        new SQLStatement("DELETE FROM likes WHERE uid = ? AND video = ?", ctx.cookie("uid"), video),
                        new SQLStatement("UPDATE videos SET likes = likes - changes() WHERE id = ?", video)
                    );
                }
            } catch (SQLException ex) {
                ex.printStackTrace();
            }
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }

    // Shares endpoint
    // /api/share/
    public void postShare(Context ctx, String video, HttpServletRequest request) {
        if (global.checkAuth(request)) {
            
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }

    // Shared endpoint (referral type stuff)
    // /api/shared
    public void postShared(Context ctx, String video, HttpServletRequest request) {
        if (global.checkAuth(request)) {

        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }

    // Comments
}
