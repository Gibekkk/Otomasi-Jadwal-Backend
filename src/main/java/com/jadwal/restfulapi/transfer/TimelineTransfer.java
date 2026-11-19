package com.jadwal.restfulapi.transfer;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.ScheduleService;
import com.jadwal.restfulapi.service.TimelineConflictService;
import com.jadwal.restfulapi.service.TimelineService;

/** Timeline hanya bisa di-export; isinya dibuat oleh generator dan diubah lewat edit/merge/split. */
@Component
public class TimelineTransfer extends AbstractEntityTransfer {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private static final List<ColumnSpec> COLUMNS = List.of(
            new ColumnSpec("Day", ""),
            new ColumnSpec("Start", ""),
            new ColumnSpec("End", "Lab sessions occupy 3 slots."),
            new ColumnSpec("Course", ""),
            new ColumnSpec("Class", "Class index of the course."),
            new ColumnSpec("Category", ""),
            new ColumnSpec("Room", ""),
            new ColumnSpec("Main Lecturer", ""),
            new ColumnSpec("Co-Lecturers", "Separated by ;"),
            new ColumnSpec("SKS", ""),
            new ColumnSpec("Type", "Theory / Lab"),
            new ColumnSpec("Conflict", "Yes when the room or main lecturer is double-booked, or the session runs past the last time slot."));

    @Autowired
    private TimelineService timelineService;

    @Autowired
    private ScheduleService scheduleService;

    @Autowired
    private TimelineConflictService conflictService;

    @Override
    public String key() {
        return "timeline";
    }

    @Override
    public String sheetName() {
        return "Timeline";
    }

    @Override
    public List<ColumnSpec> columns() {
        return COLUMNS;
    }

    @Override
    public boolean canExport(User user) {
        return user != null; // semua role melihat tab Timeline
    }

    @Override
    public boolean supportsImport() {
        return false;
    }

    @Override
    public boolean canImport(User user) {
        return false;
    }

    @Override
    public ImportResult importRows(User user, TabularData data) {
        throw new UnsupportedOperationException("Timeline Cannot Be Imported");
    }

    private record Entry(CourseSchedule cs, LocalTime end, Lecture lecture) {
    }

    @Override
    @Transactional(readOnly = true)
    public List<List<Object>> exportRows(User user) {
        List<Schedule> slots = scheduleService.findAllScheduleSortedByTimeStart();
        Map<String, Integer> order = scheduleService.buildScheduleOrderIndex(slots);
        List<Lecture> lectures = timelineService.getLectures();
        Set<String> conflicting = conflictService.findConflictingLectureIds(lectures);

        List<Entry> entries = new ArrayList<>();
        for (Lecture lecture : lectures) {
            CourseSchedule cs = lecture.getCourseScheduleId();
            if (cs == null || cs.getSksCount() <= 0 || cs.getScheduleId() == null || cs.getDay() == null
                    || cs.getCourseId() == null)
                continue;
            // Versi tampilan: lab yang melewati slot terakhir tidak menggagalkan export (ditandai Conflict).
            LocalTime end = scheduleService.resolveDisplayTimeEnd(slots, order, cs.getScheduleId(), cs.getSksCount(),
                    cs.getIsLab());
            entries.add(new Entry(cs, end, lecture));
        }
        entries.sort(Comparator
                .comparing((Entry e) -> e.cs().getDay())
                .thenComparing(e -> e.cs().getScheduleId().getTimeStart())
                .thenComparing(e -> e.cs().getCourseId().getName(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(e -> String.valueOf(e.cs().getCourseIndex())));

        List<List<Object>> rows = new ArrayList<>();
        for (Entry e : entries) {
            CourseSchedule cs = e.cs();
            String main = "";
            List<String> co = new ArrayList<>();
            for (LectureLecturer ll : e.lecture().getLectureLecturers()) {
                if (ll.getLecturerId() == null)
                    continue;
                if (Boolean.TRUE.equals(ll.getIsMainLecturer()))
                    main = ll.getLecturerId().getName();
                else
                    co.add(ll.getLecturerId().getName());
            }
            rows.add(Arrays.asList(
                    cs.getDay().toString(),
                    cs.getScheduleId().getTimeStart().format(TIME),
                    e.end() == null ? "" : e.end().format(TIME),
                    cs.getCourseId().getName(),
                    cs.getCourseIndex(),
                    cs.getCourseId().getCategoryId().getName(),
                    cs.getRoomId() == null ? "" : cs.getRoomId().getName(),
                    main,
                    TransferValues.joinList(co),
                    cs.getSksCount(),
                    Boolean.TRUE.equals(cs.getIsLab()) ? "Lab" : "Theory",
                    TransferValues.yesNo(conflicting.contains(e.lecture().getId()))));
        }
        return rows;
    }
}
