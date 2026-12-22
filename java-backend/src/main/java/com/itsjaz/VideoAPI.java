package com.itsjaz;

import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.sql.SQLException;
import java.util.Base64;

import org.json.JSONObject;

import com.itsjaz.DB.SQLStatement;

import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.UploadedFile;
import jakarta.servlet.http.HttpServletRequest;

@SuppressWarnings("CallToPrintStackTrace")
public class VideoAPI {
    private final Global global;

    public VideoAPI(Global global) {
        this.global = global;
    }

    public void getVideo(Context ctx, String video) {
        try {
            JSONObject res = DB.executeFirst(new SQLStatement("SELECT id FROM videos WHERE id = ?", video));
            if (res != null) {
                try {
                    ctx.status(HttpStatus.OK).contentType(ContentType.VIDEO_MP4).result(DB.get("vid", BodyHandlers.ofByteArray(), "File-Id", video).body());
                } catch (SQLException ex) {
                    ex.printStackTrace();
                    ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
                }
            } else ctx.status(HttpStatus.NOT_FOUND);
        } catch (SQLException ex) {
            ex.printStackTrace();
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
    public void uploadVideo(Context ctx, HttpServletRequest request) {
        if (global.checkAuth(request)) {
            if (!ctx.isMultipartFormData()) {
                ctx.status(HttpStatus.BAD_REQUEST);
                return;
            }
            UploadedFile file = ctx.uploadedFile("file"), thumbnail = ctx.uploadedFile("thumbnail");
            String title = ctx.formParam("title"), description = ctx.formParam("description");
            if (file == null || file.size() == 0 || thumbnail == null || thumbnail.size() == 0 || title == null || title.isEmpty() || description == null || description.isEmpty()){
                ctx.status(HttpStatus.BAD_REQUEST);
                return;
            }

            // Copy video into place
            String id = Global.newID();
            ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(ContentType.TEXT_PLAIN).result(id);
            try {
                DB.post("vid", BodyPublishers.ofByteArray(file.content().readAllBytes()), BodyHandlers.ofString(), "Content-Type", file.contentType(), "File-Id", id);
            } catch (SQLException | IOException ex) {
                ex.printStackTrace();
                return;
            }

            // Get thumbnail
            String thumbnailString;
            try {
                thumbnailString = "data:" + thumbnail.contentType() + ";base64," + Base64.getEncoder().encodeToString(thumbnail.content().readAllBytes());
            } catch (IOException ex) {
                ex.printStackTrace();
                return;
            }

            // Update database
            try {
                int updated = DB.executeUpdate(new SQLStatement(
                    "INSERT INTO videos (id, uid, thumbnail, title, description, views, likes, comments, shares) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    id, Global.getCookieValue("uid", request.getCookies()), thumbnailString, title, description, 0, 0, 0, 0
                ));
                if (updated != 0) ctx.status(HttpStatus.OK);
            } catch (SQLException ex) {
                ex.printStackTrace();
            }
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }
}
