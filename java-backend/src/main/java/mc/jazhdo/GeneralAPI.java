package mc.jazhdo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Date;

import org.json.JSONException;
import org.json.JSONObject;
import org.slf4j.Logger;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.Cookie;
import io.javalin.http.HttpStatus;
import io.jsonwebtoken.Jwts;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import mc.jazhdo.DB.SQLStatement;

@SuppressWarnings("CallToPrintStackTrace")
// @RequestMapping("/api")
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
    // @PostMapping(path = "/login")
    public void verifyLogin(Context ctx, HttpServletRequest request) {
        if (request.getContentType() != ContentType.APPLICATION_JSON.getMimeType()) {
            ctx.status(HttpStatus.BAD_REQUEST);
            return;
        }
        AuthRequest authRequest = ctx.bodyAsClass(AuthRequest.class);
        try {
            JSONObject result = DB.execute(new SQLStatement("SELECT id, password FROM users WHERE username = ?", authRequest.username())).getJSONObject(0);
            String id = result.getString("id");
            if (encoder.matches(authRequest.password(), result.getString("password"))) {
                Cookie tokenCookie = new Cookie("token", Jwts.builder().subject(id).issuedAt(new Date()).expiration(Date.from(new Date().toInstant().plus(Duration.ofHours(24)))).signWith(global.jwtKey).compact());
                tokenCookie.setHttpOnly(true);
                tokenCookie.setPath("/");
                ctx.cookie(tokenCookie);

                Cookie UIDCookie = new Cookie("uid", id);
                UIDCookie.setPath("/");
                ctx.cookie(UIDCookie);
                
                ctx.status(HttpStatus.OK);
            } else ctx.status(HttpStatus.UNAUTHORIZED);
        } catch (JSONException ex) {
            ctx.status(HttpStatus.NOT_FOUND);
        } catch (SQLException ex) {
            ex.printStackTrace();
            log.warn("Checking the login for user with username {} and password {} failed. Error: {}", new Object[]{authRequest.username(), authRequest.password(), ex.getMessage()});
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
    public record AuthRequest(String username, String password) {}
    // @PostMapping(path = "/signup")
    public void createLogin(Context ctx, HttpServletRequest request, HttpServletResponse response) {
        SignupRequest signupRequest = ctx.bodyAsClass(SignupRequest.class);
        try {
            String uid = Global.newID();
            int rows = DB.executeUpdate(new SQLStatement(
                "INSERT INTO users (id, pfp, username, password, displayname, bio, followers) VALUES (?, ?, ?, ?, ?, ?, ?)",
                uid, JSONObject.NULL, signupRequest.username(), encoder.encode(signupRequest.password()), uppercaseFirst(signupRequest.username()), "Hello, I'm a new user!", 0
            ));
            if (rows == 0) ctx.status(HttpStatus.UNAUTHORIZED);
            else {
                // Token cookie
                Cookie tokenCookie = new Cookie("token", Jwts.builder().subject(uid).issuedAt(new Date()).expiration(Date.from(new Date().toInstant().plus(Duration.ofHours(24)))).signWith(global.jwtKey).compact());
                tokenCookie.setHttpOnly(true);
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
    // @PostMapping(path = "/logout")
    public void logout(Context ctx, HttpServletRequest request) {
        ctx.status(HttpStatus.OK).header("Clear-Site-Data", "\"cookies\"");
    }

    // Set Bio & Display Name endpoints
    // @PostMapping(path = "/bio-display/{userid}")
    public void setBioAndDisplay(Context ctx, String userid, HttpServletRequest request) {
        if (global.checkAuth(request, userid)) {
            try {
                JSONObject json = new JSONObject(new String(request.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
                int affected = DB.executeUpdate(new SQLStatement("UPDATE users SET bio = ?, displayname = ? WHERE id = ?", json.get("bio"), json.get("display"), userid));
                if (affected == 0) ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
                else ctx.status(HttpStatus.OK);
            } catch (SQLException | IOException | JSONException ex) {
                ex.printStackTrace();
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }

    // // View endpoint
    // @PostMapping(path = "/api/views/{video}")

    // // Likes endpoints
    // @PostMapping(path = "/api/likes/{video}")
    // public ResponseEntity<Void> setLike(@PathVariable String video, HttpServletRequest request) {
    //     return switch (global.checkHostAndAuth(request, request.getParameter("uid"))) {
    //         case 0 -> {
    //             boolean toLike = request.getParameter("like").equals("true");

    //             yield ResponseEntity.ok().build();
    //         }
    //         case -1 -> ResponseEntity.status(401).build();
    //         case -2 -> ResponseEntity.status(421).build();
    //         default -> ResponseEntity.status(500).build();
    //     };
    // }

    // // Shares endpoints

}
