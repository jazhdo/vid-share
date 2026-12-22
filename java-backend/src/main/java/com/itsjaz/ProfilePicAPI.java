package com.itsjaz;

import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.sql.SQLException;

import com.github.mizosoft.methanol.MediaType;
import com.github.mizosoft.methanol.MultipartBodyPublisher;
import com.sksamuel.scrimage.ImmutableImage;
import com.sksamuel.scrimage.webp.WebpWriter;

import io.javalin.http.ContentType;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import jakarta.servlet.http.HttpServletRequest;

@SuppressWarnings("CallToPrintStackTrace")
public class ProfilePicAPI {
    private final Global global;

    public ProfilePicAPI(Global global) {
        this.global = global;
    }

    public void getProfilePic(Context ctx, String userid) {
        try {
            byte[] pfpBytes = DB.query("db/pfp", BodyPublishers.ofString(userid), BodyHandlers.ofByteArray(),  "Content-Type", "text/plain", "Accept", "image/webp").body();
            if (pfpBytes == null || pfpBytes.length == 0) ctx.status(HttpStatus.OK).contentType(ContentType.IMAGE_PNG).result(Global.defaultProfilePic);
            else ctx.status(HttpStatus.OK).contentType(ContentType.IMAGE_WEBP).result(pfpBytes);
        } catch (SQLException ex) {
            ex.printStackTrace();
            ctx.status(HttpStatus.OK).contentType(ContentType.IMAGE_PNG).result(Global.defaultProfilePic);
        }
    }
    public void setProfilePic(Context ctx, String userid, HttpServletRequest request) {
        if (global.checkAuth(request, userid)) {
            // Change the pfp file into .webp format
            byte[] pfp;
            try {
                pfp = ImmutableImage.loader().fromStream(request.getInputStream()).scaleTo(512, 512).bytes(WebpWriter.MAX_LOSSLESS_COMPRESSION);
            } catch (IOException ex) {
                ex.printStackTrace();
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
                return;
            }

            // Update database
            try {
                MultipartBodyPublisher body = MultipartBodyPublisher.newBuilder()
                    .formPart("pfp", userid + ".webp", BodyPublishers.ofByteArray(pfp), MediaType.of("image", "webp"))
                    .formPart("id", BodyPublishers.ofString(userid)).build();
                int res = Integer.parseInt(DB.req("db/pfp", (builder) -> builder.PUT(body).setHeader("Content-Type", body.mediaType().toString()), BodyHandlers.ofString()).body());
                if (res == 0) ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
                else ctx.status(HttpStatus.OK);
            } catch (SQLException ex) {
                ex.printStackTrace();
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
            }
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }
}
