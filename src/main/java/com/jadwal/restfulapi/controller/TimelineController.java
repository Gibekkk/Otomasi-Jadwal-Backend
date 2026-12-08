package com.jadwal.restfulapi.controller;

import jakarta.persistence.PersistenceContext;
import jakarta.persistence.EntityManager;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import com.jadwal.restfulapi.annotation.ErrorExample;
import com.jadwal.restfulapi.annotation.NoAuth;
import com.jadwal.restfulapi.annotation.SuccessExample;
import com.jadwal.restfulapi.dto.GenerateDTO;
import com.jadwal.restfulapi.dto.GenerateStopDTO;
import com.jadwal.restfulapi.dto.LectureDTO;
import com.jadwal.restfulapi.exception.TimelineEditException;
import com.jadwal.restfulapi.service.FreeTableService;
import com.jadwal.restfulapi.service.ScheduleService;
import com.jadwal.restfulapi.service.TimelineConflictService;
import com.jadwal.restfulapi.service.TimelineService;
import com.jadwal.restfulapi.service.AcademicPeriodService;
import com.jadwal.restfulapi.service.AuthService;
import com.jadwal.restfulapi.service.BlockedTimeService;
import com.jadwal.restfulapi.util.ErrorMessage;
import com.jadwal.restfulapi.util.FixedCategory;
import com.jadwal.restfulapi.util.HTTPCode;

import jakarta.servlet.http.HttpServletRequest;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Session;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.ArrayList;
import java.util.Comparator;

@RestController
@CrossOrigin
@RequestMapping(value = "${storage.api-prefix}/timeline")
public class TimelineController {

    private static final String LECTURE_SUMMARY_EXAMPLE = "{\"id\":\"uuid\",\"day\":\"MONDAY\",\"scheduleId\":\"uuid\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"09:10:00\",\"ruangan\":\"R.301\",\"ruanganId\":\"uuid\",\"sksCount\":2}";

    @Autowired
    private BlockedTimeService blockedTimeService;

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private TimelineService timelineService;

    @Autowired
    private FreeTableService freeTableService;

    @Autowired
    private AuthService authService;

    @Autowired
    private TimelineConflictService conflictService;

    @Autowired
    private AcademicPeriodService academicPeriodService;

    /**
     * Edit / merge / split dijalankan satu per satu. Tanpa ini, dua admin yang menyimpan bersamaan
     * sama-sama lolos cek bentrok (masing-masing belum melihat perubahan yang lain) lalu keduanya
     * tersimpan -> ruangan / dosen terpakai dobel. Transaksi service sudah commit sebelum lock dilepas.
     * (Backend berjalan sebagai satu instance.)
     */
    private final ReentrantLock lectureEditLock = new ReentrantLock();

    @PersistenceContext
    private EntityManager entityManager;

    @NoAuth
    @SuccessExample(value = "{\"monday\":[{\"id\":\"uuid\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"09:10:00\",\"mataKuliah\":\"Pemrograman Web\",\"isLab\":false,\"courseIndex\":1,\"ruangan\":\"R.301\",\"dosen\":[{\"lecturerId\":\"uuid\",\"lecturerName\":\"Dr. Andi Wijaya\",\"isMainLecturer\":true}],\"kategori\":\"Informatika\"}],\"tuesday\":[],\"wednesday\":[],\"thursday\":[],\"friday\":[]}")
    @GetMapping("/lectures")
    public ResponseEntity<Object> getLectures() {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            ArrayList<Object> monday = new ArrayList<Object>();
            ArrayList<Object> tuesday = new ArrayList<Object>();
            ArrayList<Object> wednesday = new ArrayList<Object>();
            ArrayList<Object> thursday = new ArrayList<Object>();
            ArrayList<Object> friday = new ArrayList<Object>();

            List<Schedule> sortedSchedules = scheduleService.findAllScheduleSortedByTimeStart();
            Map<String, Integer> scheduleOrderIndex = scheduleService.buildScheduleOrderIndex(sortedSchedules);

            List<Lecture> lectures = timelineService.getLectures();
            Set<String> conflictingIds = conflictService.findConflictingLectureIds(lectures);
            for (Lecture lecture : lectures) {
                CourseSchedule courseSchedule = lecture.getCourseScheduleId();
                // Satu baris rusak tidak boleh membuat seluruh timeline gagal dimuat (timeline kosong).
                if (courseSchedule == null || courseSchedule.getDay() == null || courseSchedule.getScheduleId() == null
                        || courseSchedule.getCourseId() == null || courseSchedule.getSksCount() <= 0) {
                    System.err.println("Timeline: lecture " + lecture.getId() + " skipped, incomplete course schedule");
                    continue;
                }
                Day day = courseSchedule.getDay();

                Schedule startSchedule = courseSchedule.getScheduleId();
                int sksCount = courseSchedule.getSksCount();
                Boolean isLab = courseSchedule.getIsLab();
                LocalTime timeEnd = scheduleService.resolveDisplayTimeEnd(sortedSchedules, scheduleOrderIndex,
                        startSchedule, sksCount, isLab);

                Map<String, Object> lectureData = new LinkedHashMap<>();
                lectureData.put("id", lecture.getId());
                lectureData.put("timeStart", startSchedule.getTimeStart());
                lectureData.put("timeEnd", timeEnd);
                lectureData.put("mataKuliah", courseSchedule.getCourseId().getName());
                lectureData.put("isLab", isLab);
                lectureData.put("courseIndex", courseSchedule.getCourseIndex());
                lectureData.put("ruangan", roomName(courseSchedule));
                lectureData.put("dosen", toLecturerList(lecture.getLectureLecturers()));
                lectureData.put("kategori", courseSchedule.getCourseId().getCategoryId().getName());
                lectureData.put("hasConflict", conflictingIds.contains(lecture.getId()));

                switch (day) {
                    case MONDAY -> monday.add(lectureData);
                    case TUESDAY -> tuesday.add(lectureData);
                    case WEDNESDAY -> wednesday.add(lectureData);
                    case THURSDAY -> thursday.add(lectureData);
                    case FRIDAY -> friday.add(lectureData);
                }
            }

            data = Map.ofEntries(
                    Map.entry("monday", monday),
                    Map.entry("tuesday", tuesday),
                    Map.entry("wednesday", wednesday),
                    Map.entry("thursday", thursday),
                    Map.entry("friday", friday));
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    /**
     * Bentrok ruangan / dosen utama yang ada di timeline aktif. Sesi lab
     * dihitung 3 slot walaupun tersimpan 1 slot, jadi bentrok di 2 slot
     * tambahan lab (yang tidak dibooking generator) ikut terdeteksi.
     */
    @NoAuth
    @SuccessExample(value = "[{\"type\":\"ROOM\",\"day\":\"MONDAY\",\"resourceId\":\"uuid\",\"resourceName\":\"Lab 1\",\"lectures\":[{\"id\":\"uuid\",\"label\":\"Praktikum Web (A) Lab\",\"timeStart\":\"07:30:00\",\"timeEnd\":\"10:00:00\"},{\"id\":\"uuid\",\"label\":\"Basis Data (A)\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"10:00:00\"}]}]")
    @GetMapping("/conflicts")
    public ResponseEntity<Object> getConflicts() {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            data = conflictService.findConflicts(timelineService.getLectures());
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }
        return respond(httpCode, data);
    }

    @NoAuth
    @SuccessExample(value = "[" + LECTURE_SUMMARY_EXAMPLE + "]")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @GetMapping("/lectures/{lectureId}/splits")
    public ResponseEntity<Object> getLectureSplitsById(@PathVariable String lectureId) {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            Optional<Lecture> lectureOpt = timelineService.getLectures().stream()
                    .filter(lecture -> lecture.getId().equals(lectureId))
                    .findFirst();

            if (lectureOpt.isPresent()) {
                ArrayList<Object> lectureSplitsData = new ArrayList<Object>();
                for (Lecture lecture : timelineService.getLectureSplitsByLecture(lectureOpt.get())) {
                    if (lecture.getCourseScheduleId().getSksCount() <= 0)
                        continue;
                    lectureSplitsData.add(timelineService.toSessionSummary(lecture));
                }
                data = lectureSplitsData;
            } else {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Lecture Not Found");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    @NoAuth
    @SuccessExample(value = "{\"id\":\"uuid\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"09:10:00\",\"mataKuliah\":\"Pemrograman Web\",\"isLab\":false,\"courseIndex\":1,\"ruangan\":\"R.301\",\"dosen\":[{\"lecturerId\":\"uuid\",\"lecturerName\":\"Dr. Andi Wijaya\",\"isMainLecturer\":true}],\"kategori\":\"Informatika\",\"canEdit\":false}")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @GetMapping("/lectures/{lectureId}")
    public ResponseEntity<Object> getLecturesById(HttpServletRequest request, @PathVariable String lectureId) {
        Optional<String> sessionToken = Optional.ofNullable(request.getHeader("Token"));
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            Optional<Lecture> lectureOpt = timelineService.findLectureById(lectureId);

            if (lectureOpt.isPresent()) {
                Lecture pointedLecture = lectureOpt.get();
                CourseSchedule courseSchedule = pointedLecture.getCourseScheduleId();

                List<Schedule> sortedSchedules = scheduleService.findAllScheduleSortedByTimeStart();
                Map<String, Integer> scheduleOrderIndex = scheduleService.buildScheduleOrderIndex(sortedSchedules);

                Schedule startSchedule = courseSchedule.getScheduleId();
                int sksCount = courseSchedule.getSksCount();
                Boolean isLab = courseSchedule.getIsLab();
                LocalTime timeEnd = scheduleService.resolveDisplayTimeEnd(sortedSchedules, scheduleOrderIndex,
                        startSchedule, sksCount, isLab);

                Boolean canEdit = false;
                if (sessionToken.isPresent()) {
                    Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken.get());
                    if (sessionOpt.isPresent())
                        canEdit = canEditLecture(sessionOpt.get().getUserId(), pointedLecture);
                }

                Map<String, Object> lectureData = new LinkedHashMap<>();
                lectureData.put("id", pointedLecture.getId());
                lectureData.put("timeStart", startSchedule.getTimeStart());
                lectureData.put("timeEnd", timeEnd);
                lectureData.put("mataKuliah", courseSchedule.getCourseId().getName());
                lectureData.put("isLab", isLab);
                lectureData.put("courseIndex", courseSchedule.getCourseIndex());
                lectureData.put("ruangan", roomName(courseSchedule));
                lectureData.put("dosen", toLecturerList(pointedLecture.getLectureLecturers()));
                lectureData.put("kategori", courseSchedule.getCourseId().getCategoryId().getName());
                lectureData.put("canEdit", canEdit);

                data = lectureData;
            } else {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Lecture Not Found");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    /** Jam blokir untuk tampilan timeline (publik, sama seperti /lectures). */
    @NoAuth
    @SuccessExample(value = "[{\"id\":\"uuid\",\"name\":\"Ibadah Jumat\",\"days\":[\"Friday\"],\"startScheduleId\":\"uuid\",\"endScheduleId\":\"uuid\",\"timeStart\":\"11:50:00\",\"timeEnd\":\"13:30:00\"}]")
    @GetMapping("/blockedTimes")
    public ResponseEntity<Object> getBlockedTimes() {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            List<Map<String, Object>> list = new ArrayList<>();
            for (var blockedTime : blockedTimeService.findAll()) {
                Map<String, Object> item = blockedTimeService.toResponse(blockedTime);
                item.remove("createdAt");
                item.remove("updatedAt");
                list.add(item);
            }
            data = list;
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }
        return respond(httpCode, data);
    }

    @NoAuth
    @SuccessExample(value = "[{\"id\":\"uuid\",\"timeStart\":\"07:30:00\",\"timeEnd\":\"08:20:00\"}]")
    @GetMapping("/schedules")
    public ResponseEntity<Object> getShcedules() {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            ArrayList<Object> scheduleList = new ArrayList<Object>();
            for (Schedule schedule : scheduleService.findAllSchedule()) {
                scheduleList.add(Map.ofEntries(
                        Map.entry("id", schedule.getId()),
                        Map.entry("timeStart", schedule.getTimeStart()),
                        Map.entry("timeEnd", schedule.getTimeEnd())));
            }
            data = scheduleList;
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    @NoAuth
    @SuccessExample(value = "{\"isGenerating\":false,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Status Not Found")
    @GetMapping("/status")
    public ResponseEntity<Object> getStatus() {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            Optional<FreeTable> freeTableOpt = freeTableService.findStatus();
            if (freeTableOpt.isPresent()) {
                data = freeTableService.buildStatusPayload(freeTableOpt.get(), null);
            } else {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Status Not Found");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    @SuccessExample(value = LECTURE_SUMMARY_EXAMPLE)
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @PutMapping("/lecture/{lectureId}")
    public ResponseEntity<Object> editLectureOnly(HttpServletRequest request, @RequestBody LectureDTO lectureDTO,
            @PathVariable String lectureId) {
        return handleLectureEdit(request, lectureId, lectureDTO, (lecture, dto) -> timelineService
                .toSessionSummary(timelineService.editLecture(lecture, dto)));
    }

    @SuccessExample(value = LECTURE_SUMMARY_EXAMPLE)
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @PutMapping("/lecture/{lectureId}/merge")
    public ResponseEntity<Object> editLectureMerge(HttpServletRequest request, @RequestBody LectureDTO lectureDTO,
            @PathVariable String lectureId) {
        return handleLectureEdit(request, lectureId, lectureDTO, (lecture, dto) -> timelineService
                .toSessionSummary(timelineService.mergeLectures(lecture, dto)));
    }

    @SuccessExample(value = "{\"id\":\"uuid\",\"day\":\"MONDAY\",\"scheduleId\":\"uuid\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"09:10:00\",\"ruangan\":\"R.301\",\"ruanganId\":\"uuid\",\"sksCount\":1,\"splits\":[" + LECTURE_SUMMARY_EXAMPLE + "]}")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @PutMapping("/lecture/{lectureId}/split")
    public ResponseEntity<Object> editLectureSplit(HttpServletRequest request, @RequestBody LectureDTO lectureDTO,
            @PathVariable String lectureId) {
        return handleLectureEdit(request, lectureId, lectureDTO, (lecture, dto) -> {
            List<Lecture> created = timelineService.splitLecture(lecture, dto);
            Map<String, Object> result = timelineService.toSessionSummary(lecture);
            List<Map<String, Object>> splits = new ArrayList<>();
            for (Lecture split : created)
                splits.add(timelineService.toSessionSummary(split));
            result.put("splits", splits);
            return result;
        });
    }

    @SuccessExample(value = "{\"isGenerating\":true,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "400", name = "period-missing", message = "Academic Period Cannot Be NULL")
    @ErrorExample(code = "404", name = "period-not-found", message = "Academic Period Not Found")
    @ErrorExample(code = "404", name = "not-found", message = "Status Not Found")
    @PostMapping("/generate")
    public ResponseEntity<Object> generate(HttpServletRequest request, @RequestBody GenerateDTO generateDTO) {
        String sessionToken = request.getHeader("Token");
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken);
            if (sessionOpt.isPresent()) {
                Session session = sessionOpt.get();
                User user = session.getUserId();
                if (authService.isSuperAdmin(user) || authService.isBaaAdmin(user) || authService.isProdiAdmin(user)) {
                    // Tahun ajaran & semester hanya boleh dari periode yang sudah didaftarkan
                    // Super Admin / BAA (tab Academic Year), bukan ketikan bebas.
                    Optional<AcademicPeriod> periodOpt = academicPeriodService
                            .findById(generateDTO.getAcademicPeriodId());
                    if (generateDTO.getAcademicPeriodId() == null || generateDTO.getAcademicPeriodId().isBlank()) {
                        httpCode = HTTPCode.BAD_REQUEST;
                        data = new ErrorMessage(httpCode, "Academic Period Cannot Be NULL");
                    } else if (periodOpt.isEmpty()) {
                        httpCode = HTTPCode.NOT_FOUND;
                        data = new ErrorMessage(httpCode, "Academic Period Not Found");
                    } else {
                        generateDTO.setAcademicYear(periodOpt.get().getAcademicYear());
                        generateDTO.setIsOdd(periodOpt.get().getIsOdd());
                        Optional<FreeTable> freeTableOpt = freeTableService.findStatus();
                        if (freeTableOpt.isEmpty()) {
                            httpCode = HTTPCode.NOT_FOUND;
                            data = new ErrorMessage(httpCode, "Status Not Found");
                        } else if (Boolean.TRUE.equals(freeTableOpt.get().getIsGenerating())) {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Generation In Process");
                        } else {
                            FreeTable freeTable = freeTableService.startGenerating(freeTableOpt.get(), generateDTO,
                                    user);
                            data = freeTableService.buildStatusPayload(freeTable, null);
                        }
                    }
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Access Denied");
                }
            } else {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Authentication Failed");
            }
        } catch (IllegalStateException e) {
            // Kalah balapan dengan request /generate lain yang datang bersamaan.
            httpCode = HTTPCode.FORBIDDEN;
            data = new ErrorMessage(httpCode, e.getMessage());
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    /**
     * Dipanggil startgenerate-service setelah generate sukses. Body = secret
     * key (text/plain) yang sudah dirotasi generator.
     */
    @SuccessExample(value = "{\"isGenerating\":false,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Status Not Found")
    @PostMapping("/generateComplete")
    public ResponseEntity<Object> generateComplete(@RequestBody String secretKey) {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            Optional<FreeTable> freeTableOpt = freeTableService.findStatus();
            if (freeTableOpt.isEmpty()) {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Status Not Found");
            } else if (!Boolean.TRUE.equals(freeTableOpt.get().getIsGenerating())) {
                httpCode = HTTPCode.FORBIDDEN;
                data = new ErrorMessage(httpCode, "Generation Is Not Running");
            } else if (!isValidSecret(freeTableOpt.get(), secretKey)) {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Key Invalid");
            } else {
                Optional<FreeTable> finished = freeTableService
                        .completeGeneration(freeTableOpt.get().getTimelineGenerationId().getId());
                if (finished.isPresent()) {
                    data = freeTableService.buildStatusPayload(finished.get(), null);
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Generation Is Not Running");
                }
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    /**
     * Dipanggil startgenerate-service ketika generate GAGAL. Melepas lock
     * generate dan mengembalikan timeline sebelumnya, supaya sistem tidak
     * terkunci (409 di semua endpoint tulis) selamanya.
     */
    @SuccessExample(value = "{\"isGenerating\":false,\"isOdd\":true,\"academicYear\":2026,\"message\":\"error detail\"}")
    @ErrorExample(code = "404", name = "not-found", message = "Status Not Found")
    @PostMapping("/stopGenerate")
    public ResponseEntity<Object> stopGenerate(@RequestBody GenerateStopDTO generateStopDTO) {
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            Optional<FreeTable> freeTableOpt = freeTableService.findStatus();
            if (freeTableOpt.isEmpty()) {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Status Not Found");
            } else if (!Boolean.TRUE.equals(freeTableOpt.get().getIsGenerating())) {
                httpCode = HTTPCode.FORBIDDEN;
                data = new ErrorMessage(httpCode, "Generation Is Not Running");
            } else if (!isValidSecret(freeTableOpt.get(), generateStopDTO.getSecretKey())) {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Key Invalid");
            } else {
                String reason = Optional.ofNullable(generateStopDTO.getError())
                        .filter(s -> !s.isBlank()).orElse("Generation Failed");
                Optional<FreeTable> finished = freeTableService
                        .failGeneration(freeTableOpt.get().getTimelineGenerationId().getId(), reason);
                if (finished.isPresent()) {
                    data = freeTableService.buildStatusPayload(finished.get(), reason);
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Generation Is Not Running");
                }
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    @FunctionalInterface
    private interface LectureEditAction {
        Map<String, Object> apply(Lecture lecture, LectureDTO lectureDTO);
    }

    /**
     * Auth + otorisasi + mapping error yang sama untuk edit / merge / split.
     */
    private ResponseEntity<Object> handleLectureEdit(HttpServletRequest request, String lectureId,
            LectureDTO lectureDTO, LectureEditAction action) {
        String sessionToken = request.getHeader("Token");
        HTTPCode httpCode = HTTPCode.OK;
        Object data;
        try {
            Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken);
            if (sessionOpt.isEmpty()) {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Authentication Failed");
            } else {
                User user = sessionOpt.get().getUserId();
                if (!(authService.isSuperAdmin(user) || authService.isBaaAdmin(user)
                        || authService.isProdiAdmin(user) || authService.isNtHumAdmin(user))) {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Access Denied");
                } else {
                    Optional<Lecture> lectureOpt = timelineService.findLectureById(lectureId);
                    if (lectureOpt.isEmpty()) {
                        httpCode = HTTPCode.NOT_FOUND;
                        data = new ErrorMessage(httpCode, "Lecture Not Found");
                    } else if (!canEditLecture(user, lectureOpt.get())) {
                        httpCode = HTTPCode.FORBIDDEN;
                        data = new ErrorMessage(httpCode, "Access Denied");
                    } else {
                        lectureEditLock.lock();
                        try {
                            // Dibaca ulang dari database di dalam lock: dengan open-session-in-view, entity yang
                            // dimuat sebelum lock adalah salinan cache yang bisa basi (mis. dua split bersamaan
                            // pada lecture yang sama akan menghitung sisa SKS dari angka lama).
                            entityManager.clear();
                            Lecture fresh = timelineService.findLectureById(lectureId).orElseThrow(
                                    () -> TimelineEditException.notFound("Lecture Not Found"));
                            data = action.apply(fresh, lectureDTO);
                        } finally {
                            lectureEditLock.unlock();
                        }
                    }
                }
            }
        } catch (TimelineEditException e) {
            httpCode = e.getHttpCode();
            data = new ErrorMessage(httpCode, e.getMessage());
        } catch (IllegalArgumentException e) {
            httpCode = HTTPCode.BAD_REQUEST;
            data = new ErrorMessage(httpCode, e.getMessage());
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return respond(httpCode, data);
    }

    private boolean canEditLecture(User user, Lecture lecture) {
        Category courseCategory = lecture.getCourseScheduleId().getCourseId().getCategoryId();
        if (authService.isSuperAdmin(user) || authService.isBaaAdmin(user))
            return true;
        if (authService.isProdiAdmin(user))
            return user.getProdiId() != null && courseCategory.getId().equals(user.getProdiId().getId());
        if (authService.isNtHumAdmin(user))
            return FixedCategory.isFixed(courseCategory);
        return false;
    }

    private boolean isValidSecret(FreeTable freeTable, String providedSecret) {
        if (freeTable.getSecretKey() == null || providedSecret == null)
            return false;
        return Objects.equals(freeTable.getSecretKey(), providedSecret.trim());
    }

    private ArrayList<Map<String, Object>> toLecturerList(Set<LectureLecturer> lectureLecturers) {
        ArrayList<Map<String, Object>> lecturers = new ArrayList<Map<String, Object>>();
        for (LectureLecturer lectureLecturer : lectureLecturers) {
            if (lectureLecturer.getLecturerId() == null)
                continue;
            lecturers.add(Map.of(
                    "lecturerId", lectureLecturer.getLecturerId().getId(),
                    "lecturerName", lectureLecturer.getLecturerId().getName(),
                    "isMainLecturer", lectureLecturer.getIsMainLecturer()));
        }
        // Dosen utama dulu, lalu pendamping menurut nama: urutan stabil untuk tampilan & form edit.
        lecturers.sort(Comparator
                .comparing((Map<String, Object> l) -> !Boolean.TRUE.equals(l.get("isMainLecturer")))
                .thenComparing(l -> String.valueOf(l.get("lecturerName"))));
        return lecturers;
    }

    private static String roomName(CourseSchedule courseSchedule) {
        return courseSchedule.getRoomId() == null ? "-" : courseSchedule.getRoomId().getName();
    }

    private ResponseEntity<Object> respond(HTTPCode httpCode, Object data) {
        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }
}
