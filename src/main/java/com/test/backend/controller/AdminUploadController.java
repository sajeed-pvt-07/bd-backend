package com.test.backend.controller;

import com.test.backend.service.ImageUploadService;
import com.test.backend.service.R2UploadService;
import com.test.backend.service.SongService;
import com.test.backend.service.R2UploadService.UploadTicket;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Admin-only (everything under /api/v1/admin): upload songs straight to Cloudflare R2. */
@RestController
@RequestMapping("/api/v1/admin/uploads")
public class AdminUploadController {

    /**
     * type: the song's type in admin; "party" uploads go in party/, others in bgms/.
     * replaceSongId: set when replacing a saved song's audio; its own file is overwritten.
     */
    public record UploadRequest(String fileName, long size, String type, String replaceSongId) {
    }

    /** folder: greetings, dp-eras or gifts. */
    public record ImageUploadRequest(String fileName, long size, String folder) {
    }

    private final R2UploadService uploadService;
    private final SongService songService;
    private final ImageUploadService imageUploadService;

    public AdminUploadController(R2UploadService uploadService, SongService songService, ImageUploadService imageUploadService) {
        this.uploadService = uploadService;
        this.songService = songService;
        this.imageUploadService = imageUploadService;
    }

    /** Whether the upload button can work (all R2_* settings present). */
    @GetMapping("/status")
    public Map<String, Object> status() {
        return Map.of("configured", uploadService.isConfigured(), "maxSongBytes", R2UploadService.MAX_SONG_BYTES,
                "imagesConfigured", imageUploadService.isConfigured(), "maxImageBytes", ImageUploadService.MAX_IMAGE_BYTES);
    }

    /** A one-time URL the browser PUTs the file to, plus the public link it will have. */
    @PostMapping("/song")
    public UploadTicket song(@RequestBody UploadRequest request) {
        if (request.replaceSongId() != null && !request.replaceSongId().isBlank()) {
            String currentUrl = songService.getSongById(request.replaceSongId()).getR2Url();
            return uploadService.createSongReplace(currentUrl, request.fileName(), request.size());
        }
        return uploadService.createSongUpload(request.fileName(), request.size(), request.type());
    }

    /** A one-time URL for a new image in the images bucket (never overwrites). */
    @PostMapping("/image")
    public UploadTicket image(@RequestBody ImageUploadRequest request) {
        return imageUploadService.createImageUpload(request.fileName(), request.size(), request.folder());
    }

    /** Admin sees why an upload was refused ("already exists", "too big"…), not a bare status. */
    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> refused(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", e.getReason() == null ? "" : e.getReason()));
    }
}
