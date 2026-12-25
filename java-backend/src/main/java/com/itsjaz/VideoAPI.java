package com.itsjaz;

import java.awt.Color;
import java.io.IOException;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.HexFormat;

import org.bytedeco.ffmpeg.global.avcodec;
import org.bytedeco.ffmpeg.global.avutil;
import org.bytedeco.javacv.FFmpegFrameFilter;
import org.bytedeco.javacv.FFmpegFrameGrabber;
import org.bytedeco.javacv.FFmpegFrameRecorder;
import org.bytedeco.javacv.Frame;
import org.json.JSONArray;

import com.itsjaz.DB.SQLStatement;
import com.sksamuel.scrimage.ImmutableImage;
import com.sksamuel.scrimage.webp.WebpWriter;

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
            if (DB.executeFirst(new SQLStatement("SELECT id FROM videos WHERE id = ?", video)) != null) ctx.status(HttpStatus.OK).contentType(ContentType.VIDEO_MP4).result(DB.get("vid", BodyHandlers.ofByteArray(), "File-Id", video).body());
            else ctx.status(HttpStatus.NOT_FOUND);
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

            // Convert video to 4:3 800x600 (omg this took so much research (no AI code though but I didn't figure out how to get mp4 so back to custom formats again))
            String id = Global.newID();
            try {
                // Write input to a file instead of keeping it in memory to save memory
                Path input = Files.createTempFile("video-input-", ".mp4");
                Files.copy(file.content(), input, StandardCopyOption.REPLACE_EXISTING);

                // Setup output (so moov can actually be modified)
                Path output = Files.createTempFile("video-output-", ".mp4");

                try (FFmpegFrameGrabber grabber = new FFmpegFrameGrabber(input.toFile())) {
                    // Grabber setup
                    grabber.setPixelFormat(avutil.AV_PIX_FMT_NONE);
                    grabber.start();

                    try (
                        // Auto-close because they have .close();
                        FFmpegFrameFilter filter = new FFmpegFrameFilter("scale=800:600:force_original_aspect_ratio=decrease,pad=800:600:-1:-1:color=black,format=yuv420p", grabber.getImageWidth(), grabber.getImageHeight());
                        FFmpegFrameRecorder recorder = new FFmpegFrameRecorder(output.toFile(), 800, 600, grabber.getAudioChannels());
                    ) {
                        // Filter setup
                        filter.setPixelFormat(grabber.getPixelFormat());
                        filter.setSampleFormat(grabber.getSampleFormat());
                        filter.start();

                        // Video setup
                        recorder.setFormat("mp4");
                        recorder.setFrameRate(grabber.getFrameRate());
                        recorder.setPixelFormat(avutil.AV_PIX_FMT_YUV420P);
                        recorder.setVideoOption("preset", "ultrafast");
                        recorder.setVideoBitrate(grabber.getVideoBitrate());
                        recorder.setVideoCodec(avcodec.AV_CODEC_ID_H264);
                        recorder.setOption("movflags", "+faststart"); // I think moves moov bytes of metadata to the front so videos are less laggy?

                        // Setup audio
                        boolean hasAudio = grabber.getAudioChannels() > 0;
                        if (hasAudio) {
                            recorder.setAudioCodec(avcodec.AV_CODEC_ID_AAC);
                            recorder.setSampleRate(grabber.getSampleRate());
                            recorder.setAudioBitrate(grabber.getAudioBitrate());
                        }
                        recorder.start();

                        // Get all the frames
                        Frame current;
                        while ((current = grabber.grab()) != null) {
                            // Video and audio are sent separately
                            if (current.image != null) {
                                filter.push(current);
                                // Record each pull because it can pull more than one frame
                                Frame pulled;
                                while ((pulled = filter.pull()) != null) recorder.record(pulled, avutil.AV_PIX_FMT_YUV420P);
                            } else if (current.samples != null && hasAudio) recorder.record(current);
                        }
                    }
                }

                // Copy video into place
                ctx.status(HttpStatus.INTERNAL_SERVER_ERROR).contentType(ContentType.TEXT_PLAIN).result(id);
                try {
                    DB.post("vid", BodyPublishers.ofFile(output), BodyHandlers.ofString(), "Content-Type", "video/mp4", "File-Id", id);
                } finally {
                    Files.deleteIfExists(input);
                    Files.deleteIfExists(output);
                }
            } catch (IOException | SQLException ex) {
                ex.printStackTrace();
                return;
            }

            // Convert thumbnail to 800:600 webp
            String resizedThumbnail;
            try {
                resizedThumbnail = HexFormat.of().formatHex(ImmutableImage.loader().fromStream(thumbnail.content()).fit(800, 600, Color.BLACK).bytes(WebpWriter.MAX_LOSSLESS_COMPRESSION));
            } catch (IOException ex) {
                ex.printStackTrace();
                return;
            }

            // Update database
            try {
                JSONArray updated = DB.execute(new SQLStatement(
                    "INSERT INTO videos (id, uid, thumbnail, title, description, views, likes, comments, shares) VALUES (?, ?, unhex(?), ?, ?, ?, ?, ?, ?)",
                    id, Global.getCookieValue("uid", request.getCookies()), resizedThumbnail, title, description, 0, 0, 0, 0
                ), new SQLStatement("INSERT INTO videos_search (rowid, title, description) VALUES (last_insert_rowid(), ?, ?)", title, description));
                if (updated.getJSONObject(0).getJSONObject("meta").getInt("changes") != 0) ctx.status(HttpStatus.OK);
            } catch (SQLException ex) {
                ex.printStackTrace();
            }
        } else ctx.status(HttpStatus.UNAUTHORIZED);
    }
}
