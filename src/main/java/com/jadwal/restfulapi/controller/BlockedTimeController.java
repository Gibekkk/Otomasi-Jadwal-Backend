package com.jadwal.restfulapi.controller;

import java.util.Map;
import java.util.NoSuchElementException;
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
import com.jadwal.restfulapi.dto.BlockedTimeDTO;
import com.jadwal.restfulapi.model.BlockedTime;
import com.jadwal.restfulapi.model.Session;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.BlockedTimeService;
import com.jadwal.restfulapi.service.AuthService;
import com.jadwal.restfulapi.util.ErrorMessage;
import com.jadwal.restfulapi.util.HTTPCode;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

/**
 * Jam blokir timeline: hari (checklist) + rentang slot jam, tidak boleh dipakai
 * generator maupun edit manual. Tulis: Super Admin & BAA. Baca: Super Admin,
 * BAA, Prodi Admin. Tampilan timeline publik memakai GET /timeline/blockedTimes.
 */
@RestController
@CrossOrigin
@RequiredArgsConstructor
@RequestMapping(value = "${storage.api-prefix}/blockedTime")
public class BlockedTimeController {

    private static final String EXAMPLE = "{\"id\":\"uuid\",\"name\":\"Ibadah Jumat\",\"days\":[\"Friday\"],"
            + "\"startScheduleId\":\"uuid\",\"endScheduleId\":\"uuid\",\"timeStart\":\"11:50:00\",\"timeEnd\":\"13:30:00\","
            + "\"createdAt\":\"2026-01-01T00:00:00\",\"updatedAt\":\"2026-01-01T00:00:00\"}";

    private final AuthService authService;
    private final BlockedTimeService blockedTimeService;

    @SuccessExample(value = "[" + EXAMPLE + "]")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @GetMapping
    public ResponseEntity<Object> getBlockedTimes(HttpServletRequest request) {
        try {
            requireReader(request);
            return ok(blockedTimeService.findAll().stream().map(blockedTimeService::toResponse).toList());
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = EXAMPLE)
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "not-found", message = "Blocked Time Not Found")
    @GetMapping("/{blockedTimeId}")
    public ResponseEntity<Object> getBlockedTimeById(HttpServletRequest request, @PathVariable String blockedTimeId) {
        try {
            requireReader(request);
            return ok(blockedTimeService.toResponse(find(blockedTimeId)));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = EXAMPLE)
    @ErrorExample(code = "400", name = "invalid-body", message = "Days Cannot Be Empty")
    @ErrorExample(code = "400", name = "duplicate", message = "Blocked Time Already Exist")
    @ErrorExample(code = "400", name = "range", message = "End Time Cannot Be Before Start Time")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "schedule-not-found", message = "Start Schedule Not Found")
    @PostMapping
    public ResponseEntity<Object> createBlockedTime(HttpServletRequest request,
            @RequestBody BlockedTimeDTO blockedTimeDTO) {
        try {
            User user = requireWriter(request);
            blockedTimeDTO.checkDTO();
            if (blockedTimeService.nameExists(blockedTimeDTO.getName()))
                throw new IllegalArgumentException("Blocked Time Already Exist");
            BlockedTimeService.SlotRange range = blockedTimeService.resolveRange(blockedTimeDTO);
            return ok(blockedTimeService.toResponse(blockedTimeService.create(blockedTimeDTO, range, user)));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (NoSuchElementException e) {
            return error(HTTPCode.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            return error(HTTPCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = EXAMPLE)
    @ErrorExample(code = "400", name = "invalid-body", message = "Name Cannot Be NULL")
    @ErrorExample(code = "400", name = "duplicate", message = "Blocked Time Already Exist")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "not-found", message = "Blocked Time Not Found")
    @PutMapping("/{blockedTimeId}")
    public ResponseEntity<Object> editBlockedTime(HttpServletRequest request,
            @RequestBody BlockedTimeDTO blockedTimeDTO, @PathVariable String blockedTimeId) {
        try {
            User user = requireWriter(request);
            BlockedTime blockedTime = find(blockedTimeId);
            blockedTimeDTO.checkDTO();
            if (blockedTimeService.nameExistsOther(blockedTimeDTO.getName(), blockedTime.getId()))
                throw new IllegalArgumentException("Blocked Time Already Exist");
            BlockedTimeService.SlotRange range = blockedTimeService.resolveRange(blockedTimeDTO);
            return ok(blockedTimeService.toResponse(blockedTimeService.edit(blockedTime, blockedTimeDTO, range, user)));
        } catch (ApiError e) {
            return error(e.code, e.getMessage());
        } catch (NoSuchElementException e) {
            return error(HTTPCode.NOT_FOUND, e.getMessage());
        } catch (IllegalArgumentException e) {
            return error(HTTPCode.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            return error(HTTPCode.INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    @SuccessExample(value = "{\"message\":\"Blocked Time Deleted Successfully\"}")
    @ErrorExample(code = "401", name = "session-invalid", message = "Authentication Failed")
    @ErrorExample(code = "403", name = "access-denied", message = "Access Denied")
    @ErrorExample(code = "404", name = "not-found", message = "Blocked Time Not Found")
    @DeleteMapping("/{blockedTimeId}")
    public ResponseEntity<Object> deleteBlockedTime(HttpServletRequest request, @PathVariable String blockedTimeId) {
        try {
            requireWriter(request);
            blockedTimeService.delete(find(blockedTimeId));
            return ok(Map.of("message", "Blocked Time Deleted Successfully"));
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

    private BlockedTime find(String id) {
        return blockedTimeService.findById(id)
                .orElseThrow(() -> new ApiError(HTTPCode.NOT_FOUND, "Blocked Time Not Found"));
    }

    private static ResponseEntity<Object> ok(Object body) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(body);
    }

    private static ResponseEntity<Object> error(HTTPCode code, String message) {
        return ResponseEntity.status(code.getStatus()).contentType(MediaType.APPLICATION_JSON)
                .body(new ErrorMessage(code, message));
    }
}
