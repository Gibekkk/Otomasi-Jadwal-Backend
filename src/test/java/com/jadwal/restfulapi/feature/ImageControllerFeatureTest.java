package com.jadwal.restfulapi.feature;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.util.FileSystemUtils;

/**
 * {@code GET /api/v1/images/{base64 path}} (tanpa login). Hanya boleh melayani
 * file di dalam folder upload -- dulu path apa pun di server bisa dibaca.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ImageControllerFeatureTest {

    private static final String URL = "/api/v1/images/";

    @Autowired private MockMvc mockMvc;

    @Value("${storage.upload-dir}")
    private String uploadDir;

    private Path imageFile;
    private Path secretFile;

    @BeforeEach
    void setUp() throws Exception {
        Path dir = Paths.get(uploadDir, "image-test");
        Files.createDirectories(dir);
        imageFile = dir.resolve("photo.jpeg");
        Files.write(imageFile, new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3 });
        secretFile = Files.createTempFile("secret", ".env");
        Files.writeString(secretFile, "DB_PASS=hunter2");
    }

    @AfterEach
    void tearDown() throws Exception {
        FileSystemUtils.deleteRecursively(Paths.get(uploadDir, "image-test"));
        Files.deleteIfExists(secretFile);
        try {
            Files.deleteIfExists(Paths.get(uploadDir)); // hanya kalau kosong (dibuat oleh test ini)
        } catch (java.nio.file.DirectoryNotEmptyException ignored) {
            // folder upload sungguhan berisi file lain: biarkan
        }
    }

    private static String encode(String path) {
        return Base64.getEncoder().encodeToString(path.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("an image inside the upload folder is served (relative or absolute path)")
    void servesUploadedImage() throws Exception {
        mockMvc.perform(get(URL + encode(imageFile.toString()))).andExpect(status().isOk())
                .andExpect(content().bytes(Files.readAllBytes(imageFile)));
        mockMvc.perform(get(URL + encode(imageFile.toAbsolutePath().toString()))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("SECURITY: files outside the upload folder are never served (absolute paths, ../ traversal)")
    void refusesFilesOutsideUploadFolder() throws Exception {
        mockMvc.perform(get(URL + encode(secretFile.toAbsolutePath().toString()))).andExpect(status().isNotFound());
        mockMvc.perform(get(URL + encode("/etc/passwd"))).andExpect(status().isNotFound());
        mockMvc.perform(get(URL + encode("/proc/self/environ"))).andExpect(status().isNotFound());
        mockMvc.perform(get(URL + encode(uploadDir + "/../pom.xml"))).andExpect(status().isNotFound());
        mockMvc.perform(get(URL + encode(uploadDir))).andExpect(status().isNotFound()); // folder itu sendiri
    }

    @Test
    @DisplayName("SECURITY: a symlink inside the upload folder pointing outside it is not followed")
    void refusesSymlinkEscape() throws Exception {
        Path link = Paths.get(uploadDir, "image-test", "link.jpeg");
        try {
            Files.createSymbolicLink(link, secretFile.toAbsolutePath());
        } catch (UnsupportedOperationException | java.io.IOException e) {
            return; // filesystem tanpa symlink: tidak relevan
        }
        mockMvc.perform(get(URL + encode(link.toString()))).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("missing files are 404 and invalid base64 is 400")
    void missingAndInvalid() throws Exception {
        mockMvc.perform(get(URL + encode(uploadDir + "/image-test/nope.jpeg"))).andExpect(status().isNotFound());
        mockMvc.perform(get(URL + "!!!not-base64")).andExpect(status().isBadRequest());
    }
}
