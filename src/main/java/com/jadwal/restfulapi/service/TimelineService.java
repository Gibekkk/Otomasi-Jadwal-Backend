package com.jadwal.restfulapi.service;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.dto.LectureDTO;
import com.jadwal.restfulapi.dto.LectureMergeDTO;
import com.jadwal.restfulapi.dto.LectureSplitDTO;
import com.jadwal.restfulapi.exception.TimelineEditException;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.repository.CourseScheduleRepository;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.LectureLecturerRepository;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.repository.RoomRepository;
import com.jadwal.restfulapi.repository.ScheduleRepository;

/**
 * Logika baca & edit timeline hasil generate.
 *
 * Semua operasi tulis (edit / merge / split) memvalidasi SELURUH input lebih
 * dulu, baru kemudian mengubah data, dan berjalan di dalam satu transaksi --
 * jadi request yang ditolak tidak pernah meninggalkan perubahan setengah
 * jalan.
 *
 * Merge & split hanya untuk sesi teori (non-lab). Ini konsisten dengan
 * getLectureSplitsByLecture() (daftar kandidat merge tidak pernah memuat
 * lab) dan dengan generator yang selalu membuat sesi lab sepanjang 1 SKS.
 */
@Service
public class TimelineService {

    @Autowired
    private LectureRepository lectureRepository;

    @Autowired
    private CourseScheduleRepository courseScheduleRepository;

    @Autowired
    private LectureLecturerRepository lectureLecturerRepository;

    @Autowired
    private FreeTableRepository freeTableRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private ScheduleRepository scheduleRepository;

    @Autowired
    private LecturerRepository lecturerRepository;

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private TimelineConflictService conflictService;

    // ------------------------------------------------------------------
    // Read
    // ------------------------------------------------------------------

    /**
     * Timeline yang sedang ditampilkan. Selama generate berjalan, pointer
     * free_table sudah menunjuk ke timeline_generation baru yang masih
     * kosong -- jadi yang ditampilkan adalah timeline sebelumnya sampai
     * generate selesai.
     */
    public Optional<TimelineGeneration> getActiveTimelineGeneration() {
        Optional<FreeTable> freeTableOpt = freeTableRepository.findFirstByOrderByIdAsc();
        if (freeTableOpt.isEmpty())
            return Optional.empty();
        FreeTable freeTable = freeTableOpt.get();
        if (Boolean.TRUE.equals(freeTable.getIsGenerating()) && freeTable.getPreviousTimelineGenerationId() != null)
            return Optional.of(freeTable.getPreviousTimelineGenerationId());
        return Optional.ofNullable(freeTable.getTimelineGenerationId());
    }

    public List<Lecture> getLectures() {
        return getActiveTimelineGeneration()
                .map(lectureRepository::findAllByTimelineGenerationId)
                .orElse(Collections.emptyList());
    }

    public Optional<Lecture> findLectureById(String lectureId) {
        return lectureRepository.findById(lectureId);
    }

    /**
     * Sesi lain dari course + index yang sama (non-lab) di timeline yang sama:
     * kandidat yang bisa di-merge kembali ke pointedLecture.
     */
    public ArrayList<Lecture> getLectureSplitsByLecture(Lecture pointedLecture) {
        ArrayList<Lecture> lectureSplits = new ArrayList<>();
        List<Lecture> lectures = lectureRepository.findAllByTimelineGenerationIdAndIdNot(
                pointedLecture.getTimelineGenerationId(), pointedLecture.getId());
        for (Lecture lecture : lectures) {
            if (isSameTheorySession(pointedLecture, lecture))
                lectureSplits.add(lecture);
        }
        return lectureSplits;
    }

    // ------------------------------------------------------------------
    // Write
    // ------------------------------------------------------------------

    @Transactional
    public Lecture editLecture(Lecture lecture, LectureDTO lectureDTO) {
        EditTarget target = resolveEditTarget(lectureDTO);
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        assertFitsInDay(target.schedule(), courseSchedule.getSksCount(), courseSchedule.getIsLab());
        conflictService.assertNoConflicts(lecture.getTimelineGenerationId(), Set.of(lecture.getId()),
                List.of(proposed(courseSchedule, target.day(), target.schedule(), courseSchedule.getSksCount(),
                        Boolean.TRUE.equals(courseSchedule.getIsLab()), target.room(), target.lecturer())));

        applyEdit(lecture, target);
        return lecture;
    }

    @Transactional
    public Lecture mergeLectures(Lecture lecture, LectureDTO lectureDTO) {
        EditTarget target = resolveEditTarget(lectureDTO);
        assertTheorySession(lecture, "merged");

        List<LectureMergeDTO> mergeDTOs = lectureDTO.getLectureMergeIds();
        if (mergeDTOs == null || mergeDTOs.isEmpty())
            throw TimelineEditException.badRequest("Lecture Merge IDs Cannot Be Empty");

        Set<String> mergeIds = new LinkedHashSet<>();
        for (LectureMergeDTO mergeDTO : mergeDTOs) {
            if (mergeDTO == null)
                throw TimelineEditException.badRequest("Lecture ID Cannot Be NULL");
            mergeDTO.checkDTO();
            mergeIds.add(mergeDTO.getLectureId());
        }
        if (mergeIds.contains(lecture.getId()))
            throw TimelineEditException.badRequest("A Lecture Cannot Be Merged With Itself");

        List<Lecture> lecturesToMerge = new ArrayList<>();
        int totalSks = lecture.getCourseScheduleId().getSksCount();
        for (String mergeId : mergeIds) {
            Lecture other = lectureRepository.findById(mergeId)
                    .orElseThrow(() -> TimelineEditException.notFound("Lecture To Merge Not Found: " + mergeId));
            if (!isSameTheorySession(lecture, other))
                throw TimelineEditException.badRequest(
                        "Lecture " + mergeId + " Is Not A Session Of The Same Course And Class In This Timeline");
            lecturesToMerge.add(other);
            totalSks += other.getCourseScheduleId().getSksCount();
        }
        assertFitsInDay(target.schedule(), totalSks, false);
        Set<String> excluded = new LinkedHashSet<>(mergeIds);
        excluded.add(lecture.getId());
        conflictService.assertNoConflicts(lecture.getTimelineGenerationId(), excluded,
                List.of(proposed(lecture.getCourseScheduleId(), target.day(), target.schedule(), totalSks, false,
                        target.room(), target.lecturer())));

        applyEdit(lecture, target);
        for (Lecture other : lecturesToMerge)
            deleteLecture(other);

        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        courseSchedule.setSksCount(totalSks);
        lecture.setCourseScheduleId(courseScheduleRepository.save(courseSchedule));
        return lecture;
    }

    /**
     * Pecah lecture: tiap baris lectureSplitDatas menjadi sesi BARU, dan
     * lecture asal menyimpan sisa SKS-nya (minimal 1). Sesi baru mewarisi
     * dosen (utama + pendamping) dari lecture asal.
     *
     * @return sesi-sesi baru hasil split
     */
    @Transactional
    public List<Lecture> splitLecture(Lecture lecture, LectureDTO lectureDTO) {
        EditTarget target = resolveEditTarget(lectureDTO);
        assertTheorySession(lecture, "split");

        List<LectureSplitDTO> splitDTOs = lectureDTO.getLectureSplitDatas();
        if (splitDTOs == null || splitDTOs.isEmpty())
            throw TimelineEditException.badRequest("Lecture Split Data Cannot Be Empty");

        int originalSks = lecture.getCourseScheduleId().getSksCount();
        int splitSks = 0;
        List<SplitPiece> pieces = new ArrayList<>();
        for (LectureSplitDTO splitDTO : splitDTOs) {
            if (splitDTO == null)
                throw TimelineEditException.badRequest("Lecture Split Data Cannot Be NULL");
            splitDTO.checkDTO();
            Schedule schedule = scheduleRepository.findById(splitDTO.getScheduleId())
                    .orElseThrow(() -> TimelineEditException.notFound("Schedule Not Found: " + splitDTO.getScheduleId()));
            Room room = roomRepository.findByIdAndDeletedAtIsNull(splitDTO.getRoomId())
                    .orElseThrow(() -> TimelineEditException.notFound("Room Not Found: " + splitDTO.getRoomId()));
            assertFitsInDay(schedule, splitDTO.getSks(), false);
            pieces.add(new SplitPiece(Day.fromString(splitDTO.getDay()), schedule, room, splitDTO.getSks()));
            splitSks += splitDTO.getSks();
        }

        int remainingSks = originalSks - splitSks;
        if (remainingSks < 1)
            throw TimelineEditException.badRequest("Total Split SKS (" + splitSks
                    + ") Must Be Less Than The Lecture SKS (" + originalSks
                    + "); The Original Session Keeps The Remaining SKS");
        assertFitsInDay(target.schedule(), remainingSks, false);

        CourseSchedule source = lecture.getCourseScheduleId();
        List<TimelineConflictService.ProposedSession> proposedSessions = new ArrayList<>();
        proposedSessions.add(proposed(source, target.day(), target.schedule(), remainingSks, false, target.room(),
                target.lecturer()));
        for (SplitPiece piece : pieces)
            proposedSessions.add(proposed(source, piece.day(), piece.schedule(), piece.sks(), false, piece.room(),
                    target.lecturer()));
        conflictService.assertNoConflicts(lecture.getTimelineGenerationId(), Set.of(lecture.getId()),
                proposedSessions);

        applyEdit(lecture, target);
        CourseSchedule original = lecture.getCourseScheduleId();
        original.setSksCount(remainingSks);
        lecture.setCourseScheduleId(courseScheduleRepository.save(original));

        List<Lecture> created = new ArrayList<>();
        for (SplitPiece piece : pieces)
            created.add(createSplitLecture(lecture, piece));
        return created;
    }

    /**
     * Hapus lecture beserta dosennya, dan course_schedule-nya kalau tidak ada
     * lecture lain yang masih memakainya.
     */
    @Transactional
    public void deleteLecture(Lecture lecture) {
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        lectureLecturerRepository.deleteAll(lecture.getLectureLecturers());
        lecture.getLectureLecturers().clear();
        courseSchedule.getLectures().remove(lecture);
        lectureRepository.delete(lecture);
        if (courseSchedule.getLectures().isEmpty())
            courseScheduleRepository.delete(courseSchedule);
    }

    // ------------------------------------------------------------------
    // Response helpers
    // ------------------------------------------------------------------

    public Map<String, Object> toSessionSummary(Lecture lecture) {
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        Schedule startSchedule = courseSchedule.getScheduleId();
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("id", lecture.getId());
        summary.put("day", courseSchedule.getDay());
        summary.put("scheduleId", startSchedule.getId());
        summary.put("timeStart", startSchedule.getTimeStart());
        List<Schedule> sorted = scheduleService.findAllScheduleSortedByTimeStart();
        summary.put("timeEnd", scheduleService.resolveDisplayTimeEnd(sorted, scheduleService.buildScheduleOrderIndex(sorted),
                startSchedule, courseSchedule.getSksCount(), courseSchedule.getIsLab()));
        summary.put("ruangan", courseSchedule.getRoomId() == null ? "-" : courseSchedule.getRoomId().getName());
        summary.put("ruanganId", courseSchedule.getRoomId() == null ? null : courseSchedule.getRoomId().getId());
        summary.put("sksCount", courseSchedule.getSksCount());
        return summary;
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    /** coLecturers null = pendamping tidak diubah. */
    private record EditTarget(Day day, Schedule schedule, Room room, Lecturer lecturer, List<Lecturer> coLecturers) {
    }

    private record SplitPiece(Day day, Schedule schedule, Room room, int sks) {
    }

    private EditTarget resolveEditTarget(LectureDTO lectureDTO) {
        lectureDTO.checkDTO();
        Schedule schedule = scheduleRepository.findById(lectureDTO.getScheduleId())
                .orElseThrow(() -> TimelineEditException.notFound("Schedule Not Found"));
        Room room = roomRepository.findByIdAndDeletedAtIsNull(lectureDTO.getRoomId())
                .orElseThrow(() -> TimelineEditException.notFound("Room Not Found"));
        Lecturer lecturer = lecturerRepository.findByIdAndDeletedAtIsNull(lectureDTO.getLecturerId())
                .orElseThrow(() -> TimelineEditException.notFound("Lecturer Not Found"));
        List<Lecturer> coLecturers = null;
        if (lectureDTO.getCoLecturerIds() != null) {
            coLecturers = new ArrayList<>();
            for (String coLecturerId : lectureDTO.getCoLecturerIds())
                coLecturers.add(lecturerRepository.findByIdAndDeletedAtIsNull(coLecturerId)
                        .orElseThrow(() -> TimelineEditException.notFound("Co-Lecturer Not Found: " + coLecturerId)));
        }
        return new EditTarget(Day.fromString(lectureDTO.getDay()), schedule, room, lecturer, coLecturers);
    }

    private void applyEdit(Lecture lecture, EditTarget target) {
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        courseSchedule.setDay(target.day());
        courseSchedule.setRoomId(target.room());
        courseSchedule.setScheduleId(target.schedule());
        lecture.setCourseScheduleId(courseScheduleRepository.save(courseSchedule));
        if (target.coLecturers() != null)
            removeCoLecturers(lecture);
        setMainLecturer(lecture, target.lecturer());
        if (target.coLecturers() != null)
            for (Lecturer coLecturer : target.coLecturers())
                addLecturer(lecture, coLecturer, false);
    }

    /** Hapus semua dosen pendamping (baris isMainLecturer = false). */
    private void removeCoLecturers(Lecture lecture) {
        List<LectureLecturer> coRows = new ArrayList<>();
        for (LectureLecturer lectureLecturer : lecture.getLectureLecturers())
            if (!Boolean.TRUE.equals(lectureLecturer.getIsMainLecturer()))
                coRows.add(lectureLecturer);
        lecture.getLectureLecturers().removeAll(coRows);
        lectureLecturerRepository.deleteAll(coRows);
    }

    private void addLecturer(Lecture lecture, Lecturer lecturer, boolean isMain) {
        LectureLecturer row = new LectureLecturer();
        row.setIsMainLecturer(isMain);
        row.setLecturerId(lecturer);
        row.setLectureId(lecture);
        lecture.getLectureLecturers().add(lectureLecturerRepository.save(row));
    }

    /**
     * Ganti dosen utama. Lecture hasil generate bisa saja tidak punya dosen
     * utama sama sekali (generator menyimpannya dengan fallback_reason), jadi
     * baris dosen utama dibuat kalau belum ada. Kalau dosen yang dipilih
     * sebelumnya terdaftar sebagai pendamping, baris pendamping itu dihapus
     * supaya dosen yang sama tidak tercatat dua kali.
     */
    private void setMainLecturer(Lecture lecture, Lecturer lecturer) {
        List<LectureLecturer> duplicates = new ArrayList<>();
        LectureLecturer main = null;
        for (LectureLecturer lectureLecturer : lecture.getLectureLecturers()) {
            if (Boolean.TRUE.equals(lectureLecturer.getIsMainLecturer())) {
                main = lectureLecturer;
            } else if (lectureLecturer.getLecturerId() != null
                    && lectureLecturer.getLecturerId().getId().equals(lecturer.getId())) {
                duplicates.add(lectureLecturer);
            }
        }
        for (LectureLecturer duplicate : duplicates) {
            lecture.getLectureLecturers().remove(duplicate);
            lectureLecturerRepository.delete(duplicate);
        }

        if (main == null) {
            main = new LectureLecturer();
            main.setIsMainLecturer(true);
            main.setLectureId(lecture);
            lecture.getLectureLecturers().add(main);
        }
        main.setLecturerId(lecturer);
        lectureLecturerRepository.save(main);
    }

    private Lecture createSplitLecture(Lecture source, SplitPiece piece) {
        CourseSchedule sourceSchedule = source.getCourseScheduleId();

        CourseSchedule newCourseSchedule = new CourseSchedule();
        newCourseSchedule.setName(sourceSchedule.getName());
        newCourseSchedule.setCourseIndex(sourceSchedule.getCourseIndex());
        newCourseSchedule.setIsLab(false);
        newCourseSchedule.setCourseId(sourceSchedule.getCourseId());
        newCourseSchedule.setSksCount(piece.sks());
        newCourseSchedule.setDay(piece.day());
        newCourseSchedule.setScheduleId(piece.schedule());
        newCourseSchedule.setRoomId(piece.room());
        newCourseSchedule = courseScheduleRepository.save(newCourseSchedule);

        Lecture newLecture = new Lecture();
        newLecture.setCourseScheduleId(newCourseSchedule);
        newLecture.setTimelineGenerationId(source.getTimelineGenerationId());
        newLecture = lectureRepository.save(newLecture);
        newCourseSchedule.getLectures().add(newLecture);

        for (LectureLecturer sourceLecturer : source.getLectureLecturers()) {
            LectureLecturer copy = new LectureLecturer();
            copy.setIsMainLecturer(sourceLecturer.getIsMainLecturer());
            copy.setLecturerId(sourceLecturer.getLecturerId());
            copy.setLectureId(newLecture);
            newLecture.getLectureLecturers().add(lectureLecturerRepository.save(copy));
        }
        return newLecture;
    }

    private TimelineConflictService.ProposedSession proposed(CourseSchedule courseSchedule, Day day,
            Schedule start, int sksCount, boolean isLab, Room room, Lecturer lecturer) {
        return new TimelineConflictService.ProposedSession(TimelineConflictService.label(courseSchedule), day, start,
                sksCount, isLab, room, lecturer);
    }

    private boolean isSameTheorySession(Lecture a, Lecture b) {
        CourseSchedule csA = a.getCourseScheduleId();
        CourseSchedule csB = b.getCourseScheduleId();
        return a.getTimelineGenerationId().getId().equals(b.getTimelineGenerationId().getId())
                && csA.getCourseId().getId().equals(csB.getCourseId().getId())
                && csA.getCourseIndex().equals(csB.getCourseIndex())
                && !Boolean.TRUE.equals(csA.getIsLab())
                && !Boolean.TRUE.equals(csB.getIsLab());
    }

    private void assertTheorySession(Lecture lecture, String action) {
        if (Boolean.TRUE.equals(lecture.getCourseScheduleId().getIsLab()))
            throw TimelineEditException.badRequest("Lab Sessions Cannot Be " + action.substring(0, 1).toUpperCase()
                    + action.substring(1));
    }

    private void assertFitsInDay(Schedule startSchedule, int sksCount, Boolean isLab) {
        try {
            resolveTimeEnd(startSchedule, sksCount, isLab);
        } catch (IllegalStateException e) {
            throw TimelineEditException.badRequest(e.getMessage());
        }
    }

    private LocalTime resolveTimeEnd(Schedule startSchedule, int sksCount, Boolean isLab) {
        List<Schedule> sorted = scheduleService.findAllScheduleSortedByTimeStart();
        return scheduleService.resolveTimeEnd(sorted, scheduleService.buildScheduleOrderIndex(sorted),
                startSchedule, sksCount, Boolean.TRUE.equals(isLab));
    }
}
