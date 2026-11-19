package com.jadwal.restfulapi.controller;

import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jadwal.restfulapi.annotation.NoAuth;
import com.jadwal.restfulapi.annotation.ErrorExample;
import com.jadwal.restfulapi.util.ErrorMessage;
import com.jadwal.restfulapi.util.HTTPCode;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.core.io.UrlResource;

import java.nio.file.Paths;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

@RestController
@CrossOrigin
@RequestMapping(value = "${storage.api-prefix}/images")
public class ImageController {

    @Value("${storage.api-prefix}/images/")
    private String apiEndpoint;

    @Value("${storage.upload-dir}")
    private String uploadDir;

    @NoAuth
    @ErrorExample(code = "404", name = "not-found", message = "Image Not Found")
    @ErrorExample(code = "400", name = "invalid-path", message = "Illegal base64 character 2d")
    @GetMapping("/**")
    public ResponseEntity<Object> getImage(HttpServletRequest request) throws Exception {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            String pathImage = request.getRequestURI()
                    .substring(request.getContextPath().length() + apiEndpoint.length());
            byte[] decodedBytes = Base64.getDecoder().decode(pathImage);
            String fullImagePath = new String(decodedBytes, StandardCharsets.UTF_8);
            Path path = resolveInsideUploadDir(fullImagePath);
            Resource resource = path == null ? null : new UrlResource(path.toUri());
            if (resource != null && resource.exists() && resource.isReadable()) {
                data = resource;
            } else {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Image Not Found");
            }
        } catch (IllegalArgumentException e) {
            httpCode = HTTPCode.BAD_REQUEST;
            data = new ErrorMessage(httpCode, e.getMessage());
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }
        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(httpCode == HTTPCode.OK ? MediaType.IMAGE_JPEG : MediaType.APPLICATION_JSON)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePublic())
                .body(data);
    }

    /**
     * KEAMANAN: path di URL berasal dari client. Dulu path apa pun dibaca apa adanya, sehingga
     * siapa saja (tanpa login) bisa membaca file mana pun di server (.env, kredensial Firebase,
     * /proc/self/environ berisi password database). Sekarang hanya file DI DALAM folder upload
     * (storage.upload-dir) yang dilayani; symlink ikut di-resolve supaya tidak bisa dipakai keluar.
     *
     * @return path file yang aman dilayani, atau null kalau di luar folder upload / tidak ada
     */
    private Path resolveInsideUploadDir(String requestedPath) throws java.io.IOException {
        Path base = Paths.get(uploadDir).toAbsolutePath().normalize();
        Path requested = Paths.get(requestedPath);
        Path candidate = (requested.isAbsolute() ? requested : Paths.get("").toAbsolutePath().resolve(requested))
                .normalize();
        if (!candidate.startsWith(base) || candidate.equals(base) || !Files.isRegularFile(candidate))
            return null;
        Path realBase = Files.exists(base) ? base.toRealPath() : base;
        Path real = candidate.toRealPath();
        return real.startsWith(realBase) ? real : null;
    }
}
