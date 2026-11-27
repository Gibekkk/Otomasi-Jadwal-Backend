package com.jadwal.restfulapi.controller;

import java.util.Map;
import java.util.Optional;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jadwal.restfulapi.annotation.ErrorExample;
import com.jadwal.restfulapi.annotation.SuccessExample;
import com.jadwal.restfulapi.dto.AcademicPeriodDTO;
import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.Session;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.AcademicPeriodService;
import com.jadwal.restfulapi.service.AuthService;
import com.jadwal.restfulapi.util.ErrorMessage;
import com.jadwal.restfulapi.util.HTTPCode;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

/**
 * Tahun ajaran + semester yang bisa dipilih di dropdown Generate Timeline.
 * Tulis: Super Admin & BAA. Baca: semua role yang boleh generate (Super Admin,
 * BAA, Prodi Admin), karena dropdown-nya diisi dari GET di sini.
 */
@RestController
@CrossOrigin
@RequiredArgsConstructor
@RequestMapping(value = "${storage.api-prefix}/academicPeriod")
public class AcademicPeriodController {

    private static final String EXAMPLE = "{\"id\":\"uuid\",\"academicYear\":2026,\"isOdd\":true,"
            + "\"semester\":\"Odd\",\"label\":\"2026/2027 Odd\","
            + "\"createdAt\":\"2026-01-01T00:00:00\",\"updatedAt\":\"2026-01-01T00:00:00\"}";

    private final AuthService authService;
    private final AcademicPeriodService academicPeriodService;

    @SuccessExample(value = "[" + EXAMPLE + "]")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @GetMapping
    public ResponseEntity<Object> getAcademicPeriods(HttpServletRequest request) {
        try {
            requireReader(request);
            return ok(academicPeriodService.findAll().stream().map(academicPeriodService::toResponse).toList());
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = EXAMPLE)
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "not-found", message = "Academic Period Not Found")
    @GetMapping("/{academicPeriodId}")
    public ResponseEntity<Object> getAcademicPeriodById(HttpServletRequest request,
            @PathVariable String academicPeriodId) {
        try {
            requireReader(request);
            return ok(academicPeriodService.toResponse(find(academicPeriodId)));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = EXAMPLE)
    @ErrorExample(code = "400", name = "invalid-body", message = "Academic Year Must Be Between 2000 And 2100")
    @ErrorExample(code = "400", name = "duplicate", message = "Academic Period Already Exist")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @PostMapping
    public ResponseEntity<Object> createAcademicPeriod(HttpServletRequest request,
            @RequestBody AcademicPeriodDTO academicPeriodDTO) {
        try {
            User user = requireWriter(request);
            academicPeriodDTO.checkDTO();
            if (academicPeriodService.exists(academicPeriodDTO))
                throw new IllegalArgumentException("Academic Period Already Exist");
            return ok(academicPeriodService.toResponse(academicPeriodService.create(academicPeriodDTO, user)));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            return error(HTTPCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = EXAMPLE)
    @ErrorExample(code = "400", name = "invalid-body", message = "Is Odd Cannot Be NULL")
    @ErrorExample(code = "400", name = "duplicate", message = "Academic Period Already Exist")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "not-found", message = "Academic Period Not Found")
    @PutMapping("/{academicPeriodId}")
    public ResponseEntity<Object> editAcademicPeriod(HttpServletRequest request,
            @RequestBody AcademicPeriodDTO academicPeriodDTO, @PathVariable String academicPeriodId) {
        try {
            User user = requireWriter(request);
            AcademicPeriod period = find(academicPeriodId);
            academicPeriodDTO.checkDTO();
            if (academicPeriodService.existsOther(academicPeriodDTO, period.getId()))
                throw new IllegalArgumentException("Academic Period Already Exist");
            return ok(academicPeriodService.toResponse(academicPeriodService.edit(period, academicPeriodDTO, user)));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (IllegalArgumentException e) {
            return error(HTTPCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = "{\"message\":\"Academic Period Deleted Successfully\"}")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "not-found", message = "Academic Period Not Found")
    @DeleteMapping("/{academicPeriodId}")
    public ResponseEntity<Object> deleteAcademicPeriod(HttpServletRequest request,
            @PathVariable String academicPeriodId) {
        try {
            requireWriter(request);
            academicPeriodService.delete(find(academicPeriodId));
            return ok(Map.of("message", "Academic Period Deleted Successfully"));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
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

    private User currentUser(HttpServletRequest request) {
        String token = request.getHeader("Token");
        Optional<Session> session = token == null ? Optional.empty() : authService.findSessionBySessionToken(token);
        return session.map(Session::getUserId)
                .orElseThrow(() -> new ApiError(HTTPCode.UNAUTHORIZED, "Authentication Failed"));
    }

    private User requireWriter(HttpServletRequest request) {
        User user = currentUser(request);
        if (!(authService.isSuperAdmin(user) || authService.isBaaAdmin(user)))
            throw new ApiError(HTTPCode.FORBIDDEN, "Access Denied");
        return user;
    }

    private User requireReader(HttpServletRequest request) {
        User user = currentUser(request);
        if (!(authService.isSuperAdmin(user) || authService.isBaaAdmin(user) || authService.isProdiAdmin(user)))
            throw new ApiError(HTTPCode.FORBIDDEN, "Access Denied");
        return user;
    }

    private AcademicPeriod find(String id) {
        return academicPeriodService.findById(id)
                .orElseThrow(() -> new ApiError(HTTPCode.NOT_FOUND, "Academic Period Not Found"));
    }

    private static ResponseEntity<Object> ok(Object body) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(body);
    }

    private static ResponseEntity<Object> error(HTTPCode code, String message) {
        return ResponseEntity.status(code.getStatus()).contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorMessage(code, message));
    }
}
