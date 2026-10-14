package com.jadwal.restfulapi.controller;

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
import com.jadwal.restfulapi.dto.LectureDTO;
import com.jadwal.restfulapi.handler.StatusHandler;
import com.jadwal.restfulapi.service.FreeTableService;
import com.jadwal.restfulapi.service.LecturerService;
import com.jadwal.restfulapi.service.RoomService;
import com.jadwal.restfulapi.service.ScheduleService;
import com.jadwal.restfulapi.service.TimelineService;
import com.jadwal.restfulapi.service.AuthService;
import com.jadwal.restfulapi.util.ErrorMessage;
import com.jadwal.restfulapi.util.HTTPCode;

import jakarta.servlet.http.HttpServletRequest;

import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Session;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.ArrayList;

@RestController
@CrossOrigin
@RequestMapping(value = "${storage.api-prefix}/timeline")
public class TimelineController {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private TimelineService timelineService;

    @Autowired
    private FreeTableService freeTableService;

    @Autowired
    private AuthService authService;

    @Autowired
    private RoomService roomService;

    @Autowired
    private LecturerService lecturerService;

    @Autowired
    private StatusHandler statusHandler;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private Object data = "";

    @NoAuth
    @SuccessExample(value = "{\"monday\":[{\"id\":\"uuid\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"09:10:00\",\"mataKuliah\":\"Pemrograman Web\",\"isLab\":false,\"courseIndex\":1,\"ruangan\":\"R.301\",\"dosen\":[{\"lecturerName\":\"Dr. Andi Wijaya\",\"isMainLecturer\":true}],\"kategori\":\"Informatika\"}],\"tuesday\":[],\"wednesday\":[],\"thursday\":[],\"friday\":[]}")
    @GetMapping("/lectures")
    public ResponseEntity<Object> getLectures() {
        HTTPCode httpCode = HTTPCode.OK;
        try {
            ArrayList<Object> monday = new ArrayList<Object>();
            ArrayList<Object> tuesday = new ArrayList<Object>();
            ArrayList<Object> wednesday = new ArrayList<Object>();
            ArrayList<Object> thursday = new ArrayList<Object>();
            ArrayList<Object> friday = new ArrayList<Object>();

            List<Schedule> sortedSchedules = scheduleService.findAllScheduleSortedByTimeStart();
            Map<String, Integer> scheduleOrderIndex = scheduleService.buildScheduleOrderIndex(sortedSchedules);

            for (Lecture lecture : timelineService.getLectures()) {
                CourseSchedule courseSchedule = lecture.getCourseScheduleId();
                Set<LectureLecturer> lectureLecturers = lecture.getLectureLecturers();
                ArrayList<Map<String, Object>> lecturers = new ArrayList<Map<String, Object>>();
                for (LectureLecturer lectureLecturer : lectureLecturers) {
                    lecturers.add(Map.of(
                            "lecturerName", lectureLecturer.getLecturerId().getName(),
                            "isMainLecturer", lectureLecturer.getIsMainLecturer()));
                }
                Day day = courseSchedule.getDay();

                Schedule startSchedule = courseSchedule.getScheduleId();
                int sksCount = courseSchedule.getSksCount();
                if (sksCount <= 0)
                    continue;
                Boolean isLab = courseSchedule.getIsLab();
                LocalTime timeEnd = scheduleService.resolveTimeEnd(sortedSchedules, scheduleOrderIndex,
                        startSchedule, sksCount, isLab);

                Map<String, Object> lectureData = new LinkedHashMap<>();
                lectureData.put("id", lecture.getId());
                lectureData.put("timeStart", startSchedule.getTimeStart());
                lectureData.put("timeEnd", timeEnd);
                lectureData.put("mataKuliah", courseSchedule.getCourseId().getName());
                lectureData.put("isLab", isLab);
                lectureData.put("courseIndex", courseSchedule.getCourseIndex());
                lectureData.put("ruangan", courseSchedule.getRoomId().getName());
                lectureData.put("dosen", lecturers);
                lectureData.put("kategori", courseSchedule.getCourseId().getCategoryId().getName());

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

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @NoAuth
    @SuccessExample(value = "[{\"id\":\"uuid\",\"day\":\"MONDAY\",\"scheduleId\":\"uuid\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"09:10:00\",\"ruangan\":\"R.301\",\"ruanganId\":\"7c9e6679-7425-40de-944b-e07fc1f90ae7\",\"sksCount\":2}]")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @GetMapping("/lectures/{lectureId}/splits")
    public ResponseEntity<Object> getLectureSplitsById(@PathVariable String lectureId) {
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<Lecture> lectureOpt = timelineService.getLectures().stream()
                    .filter(lecture -> lecture.getId().equals(lectureId))
                    .findFirst();

            if (lectureOpt.isPresent()) {
                Lecture pointedLecture = lectureOpt.get();
                List<Schedule> sortedSchedules = scheduleService.findAllScheduleSortedByTimeStart();
                Map<String, Integer> scheduleOrderIndex = scheduleService.buildScheduleOrderIndex(sortedSchedules);
                ArrayList<Lecture> lectureSplits = timelineService.getLectureSplitsByLecture(pointedLecture);
                ArrayList<Object> lectureSplitsData = new ArrayList<Object>();
                for (Lecture lecture : lectureSplits) {
                    CourseSchedule courseSchedule = lecture.getCourseScheduleId();
                    int sksCount = courseSchedule.getSksCount();
                    if (sksCount <= 0)
                        continue;
                    LocalTime timeEnd = scheduleService.resolveTimeEnd(sortedSchedules, scheduleOrderIndex,
                            courseSchedule.getScheduleId(), sksCount, false);

                    lectureSplitsData.add(Map.ofEntries(
                            Map.entry("id", lecture.getId()),
                            Map.entry("day", courseSchedule.getDay()),
                            Map.entry("scheduleId", courseSchedule.getScheduleId()),
                            Map.entry("timeStart", courseSchedule.getScheduleId().getTimeStart()),
                            Map.entry("timeEnd", timeEnd),
                            Map.entry("ruangan", courseSchedule.getRoomId().getName()),
                            Map.entry("ruanganId", courseSchedule.getRoomId().getId()),
                            Map.entry("sksCount", courseSchedule.getSksCount())));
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

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @NoAuth
    @SuccessExample(value = "{\"id\":\"uuid\",\"timeStart\":\"08:20:00\",\"timeEnd\":\"09:10:00\",\"mataKuliah\":\"Pemrograman Web\",\"isLab\":false,\"courseIndex\":1,\"ruangan\":\"R.301\",\"dosen\":[{\"lecturerName\":\"Dr. Andi Wijaya\",\"isMainLecturer\":true}],\"kategori\":\"Informatika\",\"canEdit\":false}")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @GetMapping("/lectures/{lectureId}")
    public ResponseEntity<Object> getLecturesById(HttpServletRequest request, @PathVariable String lectureId) {
        Optional<String> sessionToken = Optional.ofNullable(request.getHeader("Token"));
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<Lecture> lectureOpt = timelineService.findLectureById(lectureId);

            if (lectureOpt.isPresent()) {
                Lecture pointedLecture = lectureOpt.get();
                CourseSchedule courseSchedule = pointedLecture.getCourseScheduleId();

                Set<LectureLecturer> lectureLecturers = pointedLecture.getLectureLecturers();
                ArrayList<Map<String, Object>> lecturers = new ArrayList<Map<String, Object>>();
                for (LectureLecturer lectureLecturer : lectureLecturers) {
                    lecturers.add(Map.of(
                            "lecturerName", lectureLecturer.getLecturerId().getName(),
                            "isMainLecturer", lectureLecturer.getIsMainLecturer()));
                }

                List<Schedule> sortedSchedules = scheduleService.findAllScheduleSortedByTimeStart();
                Map<String, Integer> scheduleOrderIndex = scheduleService.buildScheduleOrderIndex(sortedSchedules);

                Schedule startSchedule = courseSchedule.getScheduleId();
                int sksCount = courseSchedule.getSksCount();
                Boolean isLab = courseSchedule.getIsLab();
                LocalTime timeEnd = scheduleService.resolveTimeEnd(sortedSchedules, scheduleOrderIndex,
                        startSchedule, sksCount, isLab);

                Boolean canEdit = false;
                if (sessionToken.isPresent()) {
                    Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken.get());
                    if (sessionOpt.isPresent()) {
                        Category courseCategory = courseSchedule.getCourseId().getCategoryId();
                        Session session = sessionOpt.get();
                        User user = session.getUserId();
                        if (authService.isSuperAdmin(user))
                            canEdit = true;
                        else if (authService.isBaaAdmin(user))
                            canEdit = true;
                        else if (authService.isProdiAdmin(user) && courseCategory.equals(user.getProdiId()))
                            canEdit = true;
                        else if (authService.isNtHumAdmin(user) && (courseCategory.getName().equals("Entrepreneurship")
                                || courseCategory.getName().equals("Umum")))
                            canEdit = true;
                    }
                }

                Map<String, Object> lectureData = new LinkedHashMap<>();
                lectureData.put("id", pointedLecture.getId());
                lectureData.put("timeStart", startSchedule.getTimeStart());
                lectureData.put("timeEnd", timeEnd);
                lectureData.put("mataKuliah", courseSchedule.getCourseId().getName());
                lectureData.put("isLab", isLab);
                lectureData.put("courseIndex", courseSchedule.getCourseIndex());
                lectureData.put("ruangan", courseSchedule.getRoomId().getName());
                lectureData.put("dosen", lecturers);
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

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @NoAuth
    @SuccessExample(value = "[{\"id\":\"uuid\",\"timeStart\":\"07:30:00\",\"timeEnd\":\"08:20:00\"}]")
    @GetMapping("/schedules")
    public ResponseEntity<Object> getShcedules() {
        HTTPCode httpCode = HTTPCode.OK;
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

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @NoAuth
    @SuccessExample(value = "{\"isGenerating\":false,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Status Not Found")
    @GetMapping("/status")
    public ResponseEntity<Object> getStatus() {
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<FreeTable> freeTableOpt = freeTableService.findStatus();
            if (freeTableOpt.isPresent()) {
                FreeTable freeTable = freeTableOpt.get();
                data = Map.ofEntries(
                        Map.entry("isGenerating", freeTable.getIsGenerating()),
                        Map.entry("isOdd",
                                Optional.ofNullable(freeTable.getTimelineGenerationId()).map(t -> t.getIsOdd())
                                        .orElse(false)),
                        Map.entry("academicYear", Optional.ofNullable(freeTable.getTimelineGenerationId())
                                .map(t -> t.getAcademicYear()).orElse(0)));
            } else {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Status Not Found");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @SuccessExample(value = "{\"isGenerating\":true,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @PutMapping("/lecture/{lectureId}")
    public ResponseEntity<Object> editLectureOnly(HttpServletRequest request, @RequestBody LectureDTO lectureDTO, @PathVariable String lectureId) {
        String sessionToken = request.getHeader("Token");
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken);
            if (sessionOpt.isPresent()) {
                Session session = sessionOpt.get();
                User user = session.getUserId();
                if (authService.isSuperAdmin(user) || authService.isBaaAdmin(user) || authService.isProdiAdmin(user) || authService.isNtHumAdmin(user)) {
                    lectureDTO.checkDTO();
                    Optional<Lecture> lectureOpt = timelineService.findLectureById(lectureId);
                    if (lectureOpt.isPresent()) {
                        Lecture lecture = lectureOpt.get();
                        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
                        if (authService.isProdiAdmin(user) && !courseSchedule.getCourseId().getCategoryId().equals(user.getProdiId())) {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Access Denied");
                        } else if (authService.isNtHumAdmin(user) && !(courseSchedule.getCourseId().getCategoryId().getName().equals("Entrepreneurship") || courseSchedule.getCourseId().getCategoryId().getName().equals("Umum"))) {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Access Denied");
                        } else {
                            Lecture editedLecture = timelineService.editLecture(lecture, lectureDTO,
                                    roomService.findRoomById(lectureDTO.getRoomId()).get(),
                                    lecturerService.findLecturerById(lectureDTO.getLecturerId()).get(),
                                    scheduleService.findScheduleById(lectureDTO.getScheduleId()).get());
                            data = Map.ofEntries(
                                    Map.entry("id", editedLecture.getId()),
                                    Map.entry("day", editedLecture.getCourseScheduleId().getDay()),
                                    Map.entry("scheduleId", editedLecture.getCourseScheduleId().getScheduleId()),
                                    Map.entry("timeStart", editedLecture.getCourseScheduleId().getScheduleId().getTimeStart()),
                                    Map.entry("timeEnd", scheduleService.resolveTimeEnd(
                                            scheduleService.findAllScheduleSortedByTimeStart(),
                                            scheduleService.buildScheduleOrderIndex(scheduleService.findAllScheduleSortedByTimeStart()),
                                            editedLecture.getCourseScheduleId().getScheduleId(),
                                            editedLecture.getCourseScheduleId().getSksCount(),
                                            editedLecture.getCourseScheduleId().getIsLab())),
                                    Map.entry("ruangan", editedLecture.getCourseScheduleId().getRoomId().getName()),
                                    Map.entry("ruanganId", editedLecture.getCourseScheduleId().getRoomId().getId()),
                                    Map.entry("sksCount", editedLecture.getCourseScheduleId().getSksCount()));
                        }
                        
                    } else {
                        httpCode = HTTPCode.NOT_FOUND;
                        data = new ErrorMessage(httpCode, "Lecture Not Found");
                    }
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Access Denied");
                }
            } else {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Authentication Failed");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @SuccessExample(value = "{\"isGenerating\":true,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @PutMapping("/lecture/{lectureId}/merge")
    public ResponseEntity<Object> editLectureMerge(HttpServletRequest request, @RequestBody LectureDTO lectureDTO, @PathVariable String lectureId) {
        String sessionToken = request.getHeader("Token");
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken);
            if (sessionOpt.isPresent()) {
                Session session = sessionOpt.get();
                User user = session.getUserId();
                if (authService.isSuperAdmin(user) || authService.isBaaAdmin(user) || authService.isProdiAdmin(user) || authService.isNtHumAdmin(user)) {
                    lectureDTO.checkDTO();
                    Optional<Lecture> lectureOpt = timelineService.findLectureById(lectureId);
                    if (lectureOpt.isPresent()) {
                        Lecture lecture = lectureOpt.get();
                        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
                        if (authService.isProdiAdmin(user) && !courseSchedule.getCourseId().getCategoryId().equals(user.getProdiId())) {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Access Denied");
                        } else if (authService.isNtHumAdmin(user) && !(courseSchedule.getCourseId().getCategoryId().getName().equals("Entrepreneurship") || courseSchedule.getCourseId().getCategoryId().getName().equals("Umum"))) {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Access Denied");
                        } else {
                            Lecture editedLecture = timelineService.editLecture(lecture, lectureDTO,
                                    roomService.findRoomById(lectureDTO.getRoomId()).get(),
                                    lecturerService.findLecturerById(lectureDTO.getLecturerId()).get(),
                                    scheduleService.findScheduleById(lectureDTO.getScheduleId()).get());
                            editedLecture = timelineService.mergeLectures(editedLecture, lectureDTO.getLectureMergeIds());
                            data = Map.ofEntries(
                                    Map.entry("id", editedLecture.getId()),
                                    Map.entry("day", editedLecture.getCourseScheduleId().getDay()),
                                    Map.entry("scheduleId", editedLecture.getCourseScheduleId().getScheduleId()),
                                    Map.entry("timeStart", editedLecture.getCourseScheduleId().getScheduleId().getTimeStart()),
                                    Map.entry("timeEnd", scheduleService.resolveTimeEnd(
                                            scheduleService.findAllScheduleSortedByTimeStart(),
                                            scheduleService.buildScheduleOrderIndex(scheduleService.findAllScheduleSortedByTimeStart()),
                                            editedLecture.getCourseScheduleId().getScheduleId(),
                                            editedLecture.getCourseScheduleId().getSksCount(),
                                            editedLecture.getCourseScheduleId().getIsLab())),
                                    Map.entry("ruangan", editedLecture.getCourseScheduleId().getRoomId().getName()),
                                    Map.entry("ruanganId", editedLecture.getCourseScheduleId().getRoomId().getId()),
                                    Map.entry("sksCount", editedLecture.getCourseScheduleId().getSksCount()));
                        }
                        
                    } else {
                        httpCode = HTTPCode.NOT_FOUND;
                        data = new ErrorMessage(httpCode, "Lecture Not Found");
                    }
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Access Denied");
                }
            } else {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Authentication Failed");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @SuccessExample(value = "{\"isGenerating\":true,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Lecture Not Found")
    @PutMapping("/lecture/{lectureId}/split")
    public ResponseEntity<Object> editLectureSplit(HttpServletRequest request, @RequestBody LectureDTO lectureDTO, @PathVariable String lectureId) {
        String sessionToken = request.getHeader("Token");
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken);
            if (sessionOpt.isPresent()) {
                Session session = sessionOpt.get();
                User user = session.getUserId();
                if (authService.isSuperAdmin(user) || authService.isBaaAdmin(user) || authService.isProdiAdmin(user) || authService.isNtHumAdmin(user)) {
                    lectureDTO.checkDTO();
                    Optional<Lecture> lectureOpt = timelineService.findLectureById(lectureId);
                    if (lectureOpt.isPresent()) {
                        Lecture lecture = lectureOpt.get();
                        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
                        if (authService.isProdiAdmin(user) && !courseSchedule.getCourseId().getCategoryId().equals(user.getProdiId())) {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Access Denied");
                        } else if (authService.isNtHumAdmin(user) && !(courseSchedule.getCourseId().getCategoryId().getName().equals("Entrepreneurship") || courseSchedule.getCourseId().getCategoryId().getName().equals("Umum"))) {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Access Denied");
                        } else {
                            Lecture editedLecture = timelineService.editLecture(lecture, lectureDTO,
                                    roomService.findRoomById(lectureDTO.getRoomId()).get(),
                                    lecturerService.findLecturerById(lectureDTO.getLecturerId()).get(),
                                    scheduleService.findScheduleById(lectureDTO.getScheduleId()).get());
                            editedLecture = timelineService.splitLectures(editedLecture, lectureDTO.getLectureSplitDatas());
                            data = Map.ofEntries(
                                    Map.entry("id", editedLecture.getId()),
                                    Map.entry("day", editedLecture.getCourseScheduleId().getDay()),
                                    Map.entry("scheduleId", editedLecture.getCourseScheduleId().getScheduleId()),
                                    Map.entry("timeStart", editedLecture.getCourseScheduleId().getScheduleId().getTimeStart()),
                                    Map.entry("timeEnd", scheduleService.resolveTimeEnd(
                                            scheduleService.findAllScheduleSortedByTimeStart(),
                                            scheduleService.buildScheduleOrderIndex(scheduleService.findAllScheduleSortedByTimeStart()),
                                            editedLecture.getCourseScheduleId().getScheduleId(),
                                            editedLecture.getCourseScheduleId().getSksCount(),
                                            editedLecture.getCourseScheduleId().getIsLab())),
                                    Map.entry("ruangan", editedLecture.getCourseScheduleId().getRoomId().getName()),
                                    Map.entry("ruanganId", editedLecture.getCourseScheduleId().getRoomId().getId()),
                                    Map.entry("sksCount", editedLecture.getCourseScheduleId().getSksCount()));
                        }
                        
                    } else {
                        httpCode = HTTPCode.NOT_FOUND;
                        data = new ErrorMessage(httpCode, "Lecture Not Found");
                    }
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Access Denied");
                }
            } else {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Authentication Failed");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @SuccessExample(value = "{\"isGenerating\":true,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Status Not Found")
    @PostMapping("/generate")
    public ResponseEntity<Object> generate(HttpServletRequest request, @RequestBody GenerateDTO generateDTO) {
        String sessionToken = request.getHeader("Token");
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<Session> sessionOpt = authService.findSessionBySessionToken(sessionToken);
            if (sessionOpt.isPresent()) {
                Session session = sessionOpt.get();
                User user = session.getUserId();
                if (authService.isSuperAdmin(user) || authService.isBaaAdmin(user) || authService.isProdiAdmin(user)) {
                    Optional<FreeTable> freeTableOpt = freeTableService.findStatus();
                    if (freeTableOpt.isPresent()) {
                        if (!freeTableOpt.get().getIsGenerating()) {
                            FreeTable freeTable = freeTableService.startGenerating(freeTableOpt.get(), generateDTO,
                                    user);
                            Map<String, Object> statusPayload = Map.ofEntries(
                                    Map.entry("isGenerating", freeTable.getIsGenerating()),
                                    Map.entry("isOdd",
                                            Optional.ofNullable(freeTable.getTimelineGenerationId())
                                                    .map(t -> t.getIsOdd()).orElse(false)),
                                    Map.entry("academicYear", Optional.ofNullable(freeTable.getTimelineGenerationId())
                                            .map(t -> t.getAcademicYear()).orElse(0)));
                            statusHandler.broadcast(objectMapper.writeValueAsString(statusPayload));
                            data = statusPayload;
                        } else {
                            httpCode = HTTPCode.FORBIDDEN;
                            data = new ErrorMessage(httpCode, "Generation In Process");
                        }
                    } else {
                        httpCode = HTTPCode.NOT_FOUND;
                        data = new ErrorMessage(httpCode, "Status Not Found");
                    }
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Access Denied");
                }
            } else {
                httpCode = HTTPCode.UNAUTHORIZED;
                data = new ErrorMessage(httpCode, "Authentication Failed");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

    @SuccessExample(value = "{\"isGenerating\":false,\"isOdd\":true,\"academicYear\":2026}")
    @ErrorExample(code = "404", name = "not-found", message = "Status Not Found")
    @PostMapping("/generateComplete")
    public ResponseEntity<Object> generateComplete(@RequestBody String secretKey) {
        HTTPCode httpCode = HTTPCode.OK;
        try {
            Optional<FreeTable> freeTableOpt = freeTableService.findStatus();
            if (freeTableOpt.isPresent()) {
                if (freeTableOpt.get().getIsGenerating()) {
                    if (freeTableOpt.get().getSecretKey().equals(secretKey)) {
                        FreeTable freeTable = freeTableService.stopGenerating(freeTableOpt.get());
                        Map<String, Object> statusPayload = Map.ofEntries(
                                Map.entry("isGenerating", freeTable.getIsGenerating()),
                                Map.entry("isOdd",
                                        Optional.ofNullable(freeTable.getTimelineGenerationId()).map(t -> t.getIsOdd())
                                                .orElse(false)),
                                Map.entry("academicYear", Optional.ofNullable(freeTable.getTimelineGenerationId())
                                        .map(t -> t.getAcademicYear()).orElse(0)));
                        statusHandler.broadcast(objectMapper.writeValueAsString(statusPayload));
                        data = statusPayload;
                    } else {
                        httpCode = HTTPCode.UNAUTHORIZED;
                        data = new ErrorMessage(httpCode, "Key Invalid");
                    }
                } else {
                    httpCode = HTTPCode.FORBIDDEN;
                    data = new ErrorMessage(httpCode, "Generation Is Not Running");
                }
            } else {
                httpCode = HTTPCode.NOT_FOUND;
                data = new ErrorMessage(httpCode, "Status Not Found");
            }
        } catch (Exception e) {
            httpCode = HTTPCode.INTERNAL_SERVER_ERROR;
            data = new ErrorMessage(httpCode, e.getMessage());
        }

        return ResponseEntity
                .status(httpCode.getStatus())
                .contentType(MediaType.APPLICATION_JSON)
                .body(data);
    }

}