package com.wegotcha.backend.service;

import com.cloudinary.Cloudinary;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class CloudinaryService {
    private static final Logger log = LoggerFactory.getLogger(CloudinaryService.class);
    private final Cloudinary cloudinary;

    /** Cloudinary delivery type that needs a signature even for the original. */
    private static final String PRIVATE = "authenticated";
    private static final java.net.http.HttpClient HTTP = java.net.http.HttpClient.newBuilder()
        .connectTimeout(java.time.Duration.ofSeconds(10)).build();
    private static final long MAX_SIZE = 8L * 1024 * 1024;
    private static final Set<String> ALLOWED = Set.of("image/jpeg","image/png","image/webp","image/gif");

    public record UploadResult(String secureUrl, String publicId) {}

    /** Uploads an ID photo nobody can open by link. Returns its Cloudinary id. */
    public String uploadPrivate(MultipartFile file) {
        byte[] bytes = readImage(file);
        try {
            // Not logged and always stored as JPG, so readPrivate knows the format.
            return (String) cloudinary.uploader().upload(bytes, Map.of(
                "folder", "gig-marketplace/id-checks",
                "resource_type", "image",
                "type", PRIVATE,
                "format", "jpg",
                "allowed_formats", "jpg,png,webp,gif")).get("public_id");
        } catch (Exception e) {
            log.error("Private upload failed", e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not upload the photo. Please try again.");
        }
    }

    public byte[] readPrivate(String publicId) {
        try {
            String url = cloudinary.privateDownload(publicId, "jpg", Map.of(
                "type", PRIVATE, "expires_at", System.currentTimeMillis() / 1000 + 60));
            var res = HTTP.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
                .timeout(java.time.Duration.ofSeconds(20)).build(), java.net.http.HttpResponse.BodyHandlers.ofByteArray());
            if (res.statusCode() == 200) return res.body();
            log.warn("Private photo read answered {}", res.statusCode());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("Private photo read failed: {}", e.getClass().getSimpleName()); // the message can hold the signed link
        }
        throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not load the photo. Please try again.");
    }

    /** Throws unless the photo is really gone. */
    public void deletePrivate(String publicId) {
        destroy(publicId, PRIVATE);
    }

    /** Same, for a photo shown by its link. */
    public void deletePhoto(String publicId) {
        destroy(publicId, "upload");
    }

    private void destroy(String publicId, String type) {
        Object result;
        try {
            result = cloudinary.uploader().destroy(publicId, Map.of("type", type, "invalidate", true)).get("result");
        } catch (Exception e) {
            throw new IllegalStateException("Photo delete failed", e);
        }
        if (!"ok".equals(result) && !"not found".equals(result)) throw new IllegalStateException("Photo delete answered " + result);
    }

    /** Uploads under a name chosen before the upload, so a crash leaves nothing unknown behind. Returns the link. */
    public String uploadAs(MultipartFile file, String publicId) {
        byte[] bytes = readImage(file);
        try {
            return (String) cloudinary.uploader().upload(bytes, Map.of(
                "public_id", publicId,
                "resource_type", "image",
                "allowed_formats", "jpg,png,webp,gif")).get("secure_url");
        } catch (Exception e) {
            log.error("Chat photo upload failed", e);
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Could not upload the photo. Please try again.");
        }
    }

    public UploadResult upload(MultipartFile file, String folder) {
        byte[] bytes = readImage(file);
        try {
            log.info("Cloudinary upload starting folder={} contentType={} sizeBytes={}", folder, file.getContentType(), file.getSize());
            @SuppressWarnings("unchecked")
            Map<String,Object> res = cloudinary.uploader().upload(bytes, Map.of(
                "folder", folder,
                "resource_type", "image",
                "allowed_formats", "jpg,png,webp,gif"));
            String secureUrl = (String) res.get("secure_url");
            String publicId = (String) res.get("public_id");
            log.info("Cloudinary upload succeeded publicId={} folder={}", publicId, folder);
            return new UploadResult(secureUrl, publicId);
        } catch (Exception e) {
            log.error("Cloudinary upload failed", e);
            throw new RuntimeException("Upload failed");
        }
    }

    static byte[] readImage(MultipartFile file) {
        if (file == null || file.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File must not be empty");
        if (file.getSize() > MAX_SIZE) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "File too large (max 8 MB)");
        String ct = file.getContentType();
        if (ct == null || !ALLOWED.contains(ct.toLowerCase()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported image type. Please use JPG, PNG, WebP or GIF.");
        byte[] bytes;
        try { bytes = file.getBytes(); } catch (java.io.IOException e) { throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Could not read the file"); }
        if (!looksLikeImage(bytes))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That file is not a valid image.");
        return bytes;
    }

    /** The declared content type is client-supplied, so check the real file signature too. */
    static boolean looksLikeImage(byte[] b) {
        if (b.length < 12) return false;
        boolean jpeg = (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
        boolean png = (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        boolean gif = b[0] == 'G' && b[1] == 'I' && b[2] == 'F' && b[3] == '8';
        boolean webp = b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
        return jpeg || png || gif || webp;
    }
}
