package com.jadwal.restfulapi.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.jadwal.restfulapi.exception.TimelineEditException;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.BlockedTime;
import com.jadwal.restfulapi.repository.BlockedTimeRepository;
import com.jadwal.restfulapi.repository.LectureRepository;

/**
 * Pengaman bentrok jadwal di timeline.
 *
 * Sebuah sesi menempati slot BERURUTAN sebanyak
 * ScheduleService.occupiedSlotCount(sks, isLab) -- untuk lab itu sks + 2,
 * walaupun di database (dan di generator) lab tercatat hanya 1 slot. Dua sesi
 * dianggap bentrok kalau harinya sama, rentang slotnya beririsan, dan
 * memakai ruangan yang sama ATAU dosen utama yang sama. (Dosen pendamping
 * tidak dicek, mengikuti aturan generator.)
 *
 * - assertNoConflicts(): dipanggil sebelum edit / merge / split disimpan;
 *   menolak perubahan yang membuat bentrok baru (409).
 * - findConflicts(): mendeteksi bentrok yang SUDAH ada di timeline,
 *   misalnya hasil generator yang hanya membooking 1 slot untuk lab.
 *
 * Jam blokir (BlockedTime) diperlakukan sebagai bentrok untuk semua ruangan &
 * dosen: edit ke jam blokir ditolak (409), dan sesi yang sudah terlanjur ada
 * di jam blokir (mis. blokir dibuat setelah generate) dilaporkan bertipe BLOCKED.
 */
@Service
public class TimelineConflictService {

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private LectureRepository lectureRepository;

    @Autowired
    private BlockedTimeRepository blockedTimeRepository;

    /** Jam blokir aktif dalam bentuk indeks slot, untuk dicocokkan dengan Occupancy. */
    private record BlockedRange(BlockedTime blockedTime, int startIndex, int endIndex) {

        boolean hits(Occupancy occupancy) {
            return blockedTime.getDays().contains(occupancy.day())
                    && startIndex <= occupancy.endIndex() && occupancy.startIndex() <= endIndex;
        }
    }

    private List<BlockedRange> blockedRanges(SlotIndex slotIndex) {
        List<BlockedRange> ranges = new ArrayList<>();
        for (BlockedTime blockedTime : blockedTimeRepository.findAllByDeletedAtIsNull()) {
            Integer start = slotIndex.orderIndex.get(blockedTime.getStartScheduleId().getId());
            Integer end = slotIndex.orderIndex.get(blockedTime.getEndScheduleId().getId());
            if (start == null || end == null)
                continue;
            ranges.add(new BlockedRange(blockedTime, Math.min(start, end), Math.max(start, end)));
        }
        return ranges;
    }

    private String describe(BlockedRange range, Day day, SlotIndex slotIndex) {
        return range.blockedTime().getName() + " (" + day + " "
                + slotIndex.sorted.get(range.startIndex()).getTimeStart() + "-"
                + slotIndex.timeEnd(range.endIndex()) + ")";
    }

    /** Sesi yang akan disimpan (posisi barunya), untuk dicek sebelum commit. */
    public record ProposedSession(String label, Day day, Schedule start, int sksCount, boolean isLab, Room room,
            Lecturer mainLecturer) {
    }

    private record Occupancy(Lecture lecture, String label, Day day, int startIndex, int endIndex, Room room,
            Lecturer lecturer) {

        boolean overlaps(Occupancy other) {
            return day == other.day && startIndex <= other.endIndex && other.startIndex <= endIndex;
        }

        boolean sameRoom(Occupancy other) {
            return room != null && other.room != null && room.getId().equals(other.room.getId());
        }

        boolean sameLecturer(Occupancy other) {
            return lecturer != null && other.lecturer != null && lecturer.getId().equals(other.lecturer.getId());
        }
    }

    /**
     * @param excludedLectureIds lecture yang sedang diubah / akan dihapus
     *                           dalam operasi ini (posisi lamanya diabaikan)
     * @throws TimelineEditException 409 kalau ada bentrok
     */
    public void assertNoConflicts(TimelineGeneration timelineGeneration, Collection<String> excludedLectureIds,
            List<ProposedSession> proposedSessions) {
        SlotIndex slotIndex = new SlotIndex(scheduleService.findAllScheduleSortedByTimeStart());

        List<Occupancy> proposed = new ArrayList<>();
        for (ProposedSession session : proposedSessions) {
            int start = slotIndex.indexOf(session.start());
            int end = start + ScheduleService.occupiedSlotCount(session.sksCount(), session.isLab()) - 1;
            proposed.add(new Occupancy(null, session.label(), session.day(), start, end, session.room(),
                    session.mainLecturer()));
        }

        for (BlockedRange range : blockedRanges(slotIndex)) {
            for (Occupancy candidate : proposed) {
                if (range.hits(candidate))
                    throw TimelineEditException.conflict("Time Slot Is Blocked By "
                            + describe(range, candidate.day(), slotIndex) + ": " + describe(candidate, slotIndex));
            }
        }

        // Sesi-sesi baru tidak boleh saling bentrok (mis. potongan split di
        // jam yang sama -- dosennya pasti sama).
        for (int i = 0; i < proposed.size(); i++) {
            for (int j = i + 1; j < proposed.size(); j++) {
                Occupancy a = proposed.get(i);
                Occupancy b = proposed.get(j);
                if (a.overlaps(b) && (a.sameRoom(b) || a.sameLecturer(b)))
                    throw TimelineEditException.conflict("Sessions Overlap Each Other: " + describe(a, slotIndex)
                            + " And " + describe(b, slotIndex));
            }
        }

        for (Lecture lecture : lectureRepository.findAllByTimelineGenerationId(timelineGeneration)) {
            if (excludedLectureIds.contains(lecture.getId()))
                continue;
            Occupancy existing = toOccupancy(lecture, slotIndex);
            if (existing == null)
                continue;
            for (Occupancy candidate : proposed) {
                if (!candidate.overlaps(existing))
                    continue;
                if (candidate.sameRoom(existing))
                    throw TimelineEditException.conflict("Room " + existing.room().getName()
                            + " Is Already Used By " + describe(existing, slotIndex));
                if (candidate.sameLecturer(existing))
                    throw TimelineEditException.conflict("Lecturer " + existing.lecturer().getName()
                            + " Is Already Teaching " + describe(existing, slotIndex));
            }
        }
    }

    /** Semua pasangan sesi yang bentrok di daftar lecture ini. */
    public List<Map<String, Object>> findConflicts(List<Lecture> lectures) {
        SlotIndex slotIndex = new SlotIndex(scheduleService.findAllScheduleSortedByTimeStart());
        List<Occupancy> occupancies = toOccupancies(lectures, slotIndex);

        List<Map<String, Object>> conflicts = new ArrayList<>();
        for (int i = 0; i < occupancies.size(); i++) {
            for (int j = i + 1; j < occupancies.size(); j++) {
                Occupancy a = occupancies.get(i);
                Occupancy b = occupancies.get(j);
                if (!a.overlaps(b))
                    continue;
                if (a.sameRoom(b))
                    conflicts.add(conflictEntry("ROOM", a.room().getId(), a.room().getName(), a, b, slotIndex));
                if (a.sameLecturer(b))
                    conflicts.add(conflictEntry("LECTURER", a.lecturer().getId(), a.lecturer().getName(), a, b,
                            slotIndex));
            }
        }
        // Sesi di jam blokir.
        List<BlockedRange> ranges = blockedRanges(slotIndex);
        for (Occupancy occupancy : occupancies) {
            for (BlockedRange range : ranges) {
                if (!range.hits(occupancy))
                    continue;
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("type", "BLOCKED");
                entry.put("day", occupancy.day());
                entry.put("resourceId", range.blockedTime().getId());
                entry.put("resourceName", range.blockedTime().getName());
                entry.put("lectures", List.of(sessionInfo(occupancy, slotIndex)));
                conflicts.add(entry);
            }
        }
        // Sesi yang melewati slot terakhir hari itu (lab = 3 slot, tapi generator membooking 1).
        for (Occupancy occupancy : occupancies) {
            if (slotIndex.overflows(occupancy)) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("type", "OVERFLOW");
                entry.put("day", occupancy.day());
                entry.put("resourceId", null);
                entry.put("resourceName", "Ends After The Last Time Slot");
                entry.put("lectures", List.of(sessionInfo(occupancy, slotIndex)));
                conflicts.add(entry);
            }
        }
        return conflicts;
    }

    public Set<String> findConflictingLectureIds(List<Lecture> lectures) {
        SlotIndex slotIndex = new SlotIndex(scheduleService.findAllScheduleSortedByTimeStart());
        List<Occupancy> occupancies = toOccupancies(lectures, slotIndex);
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < occupancies.size(); i++) {
            for (int j = i + 1; j < occupancies.size(); j++) {
                Occupancy a = occupancies.get(i);
                Occupancy b = occupancies.get(j);
                if (a.overlaps(b) && (a.sameRoom(b) || a.sameLecturer(b))) {
                    ids.add(a.lecture().getId());
                    ids.add(b.lecture().getId());
                }
            }
        }
        List<BlockedRange> ranges = blockedRanges(slotIndex);
        for (Occupancy occupancy : occupancies) {
            if (slotIndex.overflows(occupancy) || ranges.stream().anyMatch(range -> range.hits(occupancy)))
                ids.add(occupancy.lecture().getId());
        }
        return ids;
    }

    // ------------------------------------------------------------------

    private List<Occupancy> toOccupancies(List<Lecture> lectures, SlotIndex slotIndex) {
        List<Occupancy> occupancies = new ArrayList<>();
        for (Lecture lecture : lectures) {
            Occupancy occupancy = toOccupancy(lecture, slotIndex);
            if (occupancy != null)
                occupancies.add(occupancy);
        }
        return occupancies;
    }

    private Occupancy toOccupancy(Lecture lecture, SlotIndex slotIndex) {
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        if (courseSchedule == null || courseSchedule.getSksCount() <= 0 || courseSchedule.getScheduleId() == null
                || courseSchedule.getDay() == null || courseSchedule.getCourseId() == null)
            return null;
        Integer start = slotIndex.orderIndex.get(courseSchedule.getScheduleId().getId());
        if (start == null)
            return null;
        int end = start + ScheduleService.occupiedSlotCount(courseSchedule.getSksCount(), courseSchedule.getIsLab())
                - 1;
        return new Occupancy(lecture, label(courseSchedule), courseSchedule.getDay(), start, end,
                courseSchedule.getRoomId(), mainLecturer(lecture));
    }

    private Lecturer mainLecturer(Lecture lecture) {
        for (LectureLecturer lectureLecturer : lecture.getLectureLecturers()) {
            if (Boolean.TRUE.equals(lectureLecturer.getIsMainLecturer()))
                return lectureLecturer.getLecturerId();
        }
        return null;
    }

    public static String label(CourseSchedule courseSchedule) {
        return courseSchedule.getCourseId().getName() + " (" + courseSchedule.getCourseIndex() + ")"
                + (Boolean.TRUE.equals(courseSchedule.getIsLab()) ? " Lab" : "");
    }

    private Map<String, Object> conflictEntry(String type, String resourceId, String resourceName, Occupancy a,
            Occupancy b, SlotIndex slotIndex) {
        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("type", type);
        entry.put("day", a.day());
        entry.put("resourceId", resourceId);
        entry.put("resourceName", resourceName);
        entry.put("lectures", List.of(sessionInfo(a, slotIndex), sessionInfo(b, slotIndex)));
        return entry;
    }

    private Map<String, Object> sessionInfo(Occupancy occupancy, SlotIndex slotIndex) {
        Map<String, Object> info = new LinkedHashMap<>();
        info.put("id", occupancy.lecture().getId());
        info.put("label", occupancy.label());
        info.put("timeStart", slotIndex.sorted.get(occupancy.startIndex()).getTimeStart());
        info.put("timeEnd", slotIndex.timeEnd(occupancy.endIndex()));
        return info;
    }

    private String describe(Occupancy occupancy, SlotIndex slotIndex) {
        return occupancy.label() + " On " + occupancy.day() + " "
                + slotIndex.sorted.get(Math.min(occupancy.startIndex(), slotIndex.sorted.size() - 1)).getTimeStart()
                + "-" + slotIndex.timeEnd(occupancy.endIndex());
    }

    private static final class SlotIndex {
        private final List<Schedule> sorted;
        private final Map<String, Integer> orderIndex = new LinkedHashMap<>();

        SlotIndex(List<Schedule> sorted) {
            this.sorted = sorted;
            for (int i = 0; i < sorted.size(); i++)
                orderIndex.put(sorted.get(i).getId(), i);
        }

        int indexOf(Schedule schedule) {
            Integer index = orderIndex.get(schedule.getId());
            if (index == null)
                throw TimelineEditException.notFound("Schedule Not Found: " + schedule.getId());
            return index;
        }

        boolean overflows(Occupancy occupancy) {
            return occupancy.endIndex() >= sorted.size();
        }

        Object timeEnd(int endIndex) {
            return sorted.get(Math.min(endIndex, sorted.size() - 1)).getTimeEnd();
        }
    }
}
