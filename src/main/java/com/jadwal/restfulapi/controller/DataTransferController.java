package com.jadwal.restfulapi.controller;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.jadwal.restfulapi.annotation.ErrorExample;
import com.jadwal.restfulapi.annotation.SuccessExample;
import com.jadwal.restfulapi.model.Session;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.AuthService;
import com.jadwal.restfulapi.transfer.EntityTransfer;
import com.jadwal.restfulapi.transfer.ImportResult;
import com.jadwal.restfulapi.transfer.ImportValidationException;
import com.jadwal.restfulapi.transfer.TabularData;
import com.jadwal.restfulapi.transfer.TabularFileCodec;
import com.jadwal.restfulapi.transfer.TabularFormat;
import com.jadwal.restfulapi.util.ErrorMessage;
import com.jadwal.restfulapi.util.HTTPCode;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Import / export data tab sebagai XLSX atau CSV.
 *
 * <ul>
 * <li>{@code GET /data/{type}/export?format=xlsx|csv}: data yang terlihat user di tab itu.</li>
 * <li>{@code GET /data/{type}/template?format=xlsx|csv}: header + 1 baris contoh (+ sheet "Guide" di XLSX).</li>
 * <li>Baris 2 (baris data pertama) selalu baris contoh: ditulis oleh template & export tab yang bisa
 * di-import, dan selalu dilewati saat import (nomornya dikembalikan sebagai {@code exampleRow}).</li>
 * <li>{@code POST /data/{type}/import} (multipart, field {@code file}): tambah / perbarui data,
 * all-or-nothing. Tidak pernah menghapus data yang tidak ada di file.</li>
 * </ul>
 *
 * Type: room, lab, specialization, submajor, course, lecturer, timeline (export saja).
 * User dan kategori/prodi sengaja tidak tersedia.
 */
@RestController
@CrossOrigin(exposedHeaders = HttpHeaders.CONTENT_DISPOSITION)
@RequestMapping(value = "${storage.api-prefix}/data")
public class DataTransferController {

    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm");

    private final AuthService authService;
    private final TabularFileCodec codec;
    private final Map<String, EntityTransfer> transfers;
    /** Import dijalankan satu per satu, supaya dua import bersamaan tidak sama-sama membuat nama yang sama. */
    private final ReentrantLock importLock = new ReentrantLock();

    public DataTransferController(AuthService authService, TabularFileCodec codec, List<EntityTransfer> transfers) {
        this.authService = authService;
        this.codec = codec;
        this.transfers = transfers.stream().collect(Collectors.toMap(EntityTransfer::key, Function.identity()));
    }

    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "unknown-type", message = "Unknown Data Type: users")
    @ErrorExample(code = "400", name = "bad-format", message = "Unsupported Format: pdf (Use xlsx Or csv)")
    @GetMapping("/{type}/export")
    public ResponseEntity<?> export(HttpServletRequest request, @PathVariable String type,
            @RequestParam(required = false) String format) {
        try {
            EntityTransfer transfer = findTransfer(type);
            User user = currentUser(request);
            if (!transfer.canExport(user))
                return error(HTTPCode.FORBIDDEN, "Access Denied");
            TabularFormat tabularFormat = TabularFormat.fromParam(format);
            // Tab yang bisa di-import diberi baris contoh juga, supaya file export bisa langsung
            // di-import kembali (baris 2 selalu dilewati saat import).
            List<Object> example = transfer.supportsImport() ? transfer.exampleRow(user) : null;
            byte[] bytes = codec.write(tabularFormat, transfer.sheetName(), transfer.columns(), example,
                    transfer.exportRows(user), false);
            return file(bytes, tabularFormat, transfer.key() + "-" + LocalDateTime.now().format(FILE_STAMP));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            return error(HTTPCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "400", name = "export-only", message = "Timeline Can Only Be Exported")
    @GetMapping("/{type}/template")
    public ResponseEntity<?> template(HttpServletRequest request, @PathVariable String type,
            @RequestParam(required = false) String format) {
        try {
            EntityTransfer transfer = findTransfer(type);
            User user = currentUser(request);
            if (!transfer.supportsImport())
                return error(HTTPCode.BAD_REQUEST, transfer.sheetName() + " Can Only Be Exported");
            if (!transfer.canImport(user))
                return error(HTTPCode.FORBIDDEN, "Access Denied");
            TabularFormat tabularFormat = TabularFormat.fromParam(format);
            byte[] bytes = codec.write(tabularFormat, transfer.sheetName(), transfer.columns(),
                    transfer.exampleRow(user), List.of(), true);
            return file(bytes, tabularFormat, transfer.key() + "-template");
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            return error(HTTPCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = "{\"message\":\"Import Finished: 3 Created, 5 Updated\",\"created\":3,\"updated\":5,"
            + "\"exampleRow\":2,\"skipped\":[{\"row\":7,\"message\":\"Course \\\"Fisika\\\" Belongs To Teknik Sipil, Which You Cannot Edit\"}]}")
    @ErrorExample(code = "400", name = "invalid-rows", message = "Import Failed, Nothing Was Saved: 2 Problems Found")
    @ErrorExample(code = "400", name = "bad-file", message = "Unsupported File Type, Upload A .xlsx Or .csv File")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @PostMapping(value = "/{type}/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> importFile(HttpServletRequest request, @PathVariable String type,
            @RequestParam(value = "file", required = false) MultipartFile file) {
        try {
            EntityTransfer transfer = findTransfer(type);
            User user = currentUser(request);
            if (!transfer.supportsImport())
                return error(HTTPCode.BAD_REQUEST, transfer.sheetName() + " Can Only Be Exported");
            if (!transfer.canImport(user))
                return error(HTTPCode.FORBIDDEN, "Access Denied");

            TabularData data = codec.read(file);
            ImportResult result;
            importLock.lock();
            try {
                result = transfer.importRows(user, data); // transaksi sudah commit / rollback saat return
            } finally {
                importLock.unlock();
            }

            Map<String, Object> body = new LinkedHashMap<>();
            String message = "Import Finished: " + result.created() + " Created, " + result.updated() + " Updated";
            if (!result.skipped().isEmpty())
                message += ", " + result.skipped().size() + " Skipped";
            body.put("message", message);
            body.put("created", result.created());
            body.put("updated", result.updated());
            body.put("skipped", result.skipped());
            body.put("exampleRow", data.exampleRowNumber());
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(body);
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (ImportValidationException e) {
            ErrorMessage base = new ErrorMessage(HTTPCode.BAD_REQUEST, e.getMessage());
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("HTTPMessage", base.getHTTPMessage());
            body.put("detail", base.getDetail());
            body.put("message", base.getMessage());
            body.put("errors", e.getErrors());
            return ResponseEntity.status(HTTPCode.BAD_REQUEST.getStatus()).contentType(MediaType.APPLICATION_JSON)
                    .body(body);
        } catch (IllegalArgumentException e) {
            return error(HTTPCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- helpers

    private static class ApiError extends RuntimeException {
        private final HTTPCode code;

        ApiError(HTTPCode code, String message) {
            super(message);
            this.code = code;
        }
    }

    private EntityTransfer findTransfer(String type) {
        EntityTransfer transfer = transfers.get(type == null ? "" : type.trim().toLowerCase());
        if (transfer == null)
            throw new ApiError(HTTPCode.NOT_FOUND, "Unknown Data Type: " + type);
        return transfer;
    }

    private User currentUser(HttpServletRequest request) {
        String token = request.getHeader("Token");
        if (token == null || token.isBlank())
            throw new ApiError(HTTPCode.UNAUTHORIZED, "Authentication Failed");
        Optional<Session> session = authService.findSessionBySessionToken(token);
        return session.map(Session::getUserId)
                .orElseThrow(() -> new ApiError(HTTPCode.UNAUTHORIZED, "Authentication Failed"));
    }

    private static ResponseEntity<Object> error(HTTPCode code, String message) {
        return ResponseEntity.status(code.getStatus()).contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorMessage(code, message));
    }

    private static ResponseEntity<byte[]> file(byte[] bytes, TabularFormat format, String baseName) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(format.getContentType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(baseName + "." + format.getExtension())
                .build());
        headers.setContentLength(bytes.length);
        return ResponseEntity.ok().headers(headers).body(bytes);
    }
}
