package com.jadwal.restfulapi.transfer;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.dto.LecturerDTO;
import com.jadwal.restfulapi.dto.LecturerScheduleDTO;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.LecturerSchedule;
import com.jadwal.restfulapi.model.LecturerScheduleTime;
import com.jadwal.restfulapi.model.LecturerSpecialization;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Religion;
import com.jadwal.restfulapi.service.LecturerService;
import com.jadwal.restfulapi.service.ScheduleService;

/**
 * Dosen + jam ketersediaan DLB. Ketersediaan ditulis per hari sebagai rentang
 * jam, mis. kolom Monday = "07:00-09:30; 13:00-15:00". Semua kolom hari kosong =
 * bukan DLB (bisa mengajar kapan saja).
 */
@Component
public class LecturerTransfer extends AbstractEntityTransfer {

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern RANGE = Pattern
            .compile("^(\\d{1,2})[:.](\\d{2})\\s*(?:-|–|—|to|s/d|sd)\\s*(\\d{1,2})[:.](\\d{2})$",
                    Pattern.CASE_INSENSITIVE);

    private static final Map<String, Religion> RELIGION_ALIASES = Map.ofEntries(
            Map.entry("kristen", Religion.CHRISTIAN),
            Map.entry("protestan", Religion.CHRISTIAN),
            Map.entry("kristen protestan", Religion.CHRISTIAN),
            Map.entry("katolik", Religion.CATHOLIC),
            Map.entry("katholik", Religion.CATHOLIC),
            Map.entry("kristen katolik", Religion.CATHOLIC),
            Map.entry("hindu", Religion.HINDUISM),
            Map.entry("buddha", Religion.BUDDHISM),
            Map.entry("budha", Religion.BUDDHISM),
            Map.entry("buddhist", Religion.BUDDHISM),
            Map.entry("konghucu", Religion.CONFUCIANISM),
            Map.entry("khonghucu", Religion.CONFUCIANISM),
            Map.entry("muslim", Religion.ISLAM));

    private static final Set<String> MALE_WORDS = Set.of("male", "m", "man", "l", "laki-laki", "laki laki", "pria");
    private static final Set<String> FEMALE_WORDS = Set.of("female", "f", "woman", "p", "perempuan", "wanita");

    private static final List<ColumnSpec> COLUMNS;

    static {
        List<ColumnSpec> columns = new ArrayList<>(List.of(
                new ColumnSpec("ID", "Leave empty for new rows. Filled in by export. Lecturer names are not unique, so use the ID to update a specific lecturer when two share a name."),
                new ColumnSpec("Name", "Required. Max 50 characters. Without an ID, a row updates the lecturer with that name in your scope, or creates a new one."),
                new ColumnSpec("Category", "Prodi / category name. Required for new lecturers (ignored for Prodi Admins: always your own prodi). NTHUM Admins: Umum or Entrepreneurship only."),
                new ColumnSpec("Gender", "Male / Female (L / P also accepted). Required for new lecturers."),
                new ColumnSpec("Religion", "One of: " + Arrays.stream(Religion.values()).map(Religion::toString).collect(Collectors.joining(", "))
                        + " (Indonesian names such as Kristen, Katolik, Konghucu also accepted). Required for new lecturers."),
                new ColumnSpec("Interdiscipline", "Yes / No. Default No."),
                new ColumnSpec("Active", "Yes / No. Default Yes."),
                new ColumnSpec("Specializations", "Specialization names, e.g. \"Web Development; Software Engineering\". "
                        + TransferValues.LIST_GUIDE + " Empty = none.")));
        for (Day day : Day.values()) {
            columns.add(new ColumnSpec(day.toString(),
                    "DLB availability on " + day + ": time ranges written start-end, e.g. \"07:30-09:10; 13:20-15:00\". "
                            + TransferValues.LIST_GUIDE + " Spaces around - are also fine (\"07:30 - 09:10\"). "
                            + "Each range must start at a slot start time and end at a slot end time. "
                            + "Leave every day empty for a lecturer who is available any time (not DLB)."));
        }
        COLUMNS = List.copyOf(columns);
    }

    @Autowired
    private LecturerService lecturerService;

    @Autowired
    private ScheduleService scheduleService;

    @Override
    public String key() {
        return "lecturer";
    }

    @Override
    public String sheetName() {
        return "Lecturers";
    }

    @Override
    public List<ColumnSpec> columns() {
        return COLUMNS;
    }

    @Override
    public boolean canExport(User user) {
        return isSuper(user) || isProdi(user) || isNtHum(user);
    }

    @Override
    public boolean canImport(User user) {
        // Prodi Admin tanpa prodi tidak punya kategori tujuan.
        return canExport(user) && !(isProdi(user) && user.getProdiId() == null);
    }

    private boolean isVisible(User user, Lecturer lecturer) {
        if (isProdi(user))
            return Boolean.TRUE.equals(lecturer.getIsInterdiscipline()) || canManageCategory(user, lecturer.getCategoryId());
        return true; // Super & NTHUM melihat semua dosen di GET /lecturer
    }

    /** Sama dengan GET /lecturer per role. */
    private List<Lecturer> visibleLecturers(User user) {
        if (isProdi(user))
            return lecturerService.findLecturerByCategoryAndInterdiscipline(user.getProdiId());
        return lecturerService.findAllLecturer();
    }

    @Override
    public List<Object> exampleRow(User user) {
        List<Object> row = new ArrayList<>(List.of(TransferValues.EXAMPLE_MARKER, "Budi Santoso", exampleCategory(user), "Male", "Islam",
                "No", "Yes", "Web Development; Software Engineering"));
        // Contoh dosen DLB: jam diambil dari slot yang benar-benar ada, supaya contohnya valid.
        List<Schedule> slots = scheduleService.findAllScheduleSortedByTimeStart();
        for (Day day : Day.values()) {
            String value = "";
            if (day == Day.MONDAY && slots.size() >= 2) {
                value = range(slots, 0, 1);
                if (slots.size() >= 9)
                    value += TransferValues.LIST_SEPARATOR + range(slots, 7, 8);
            } else if (day == Day.WEDNESDAY && slots.size() >= 3) {
                value = range(slots, 0, 2);
            }
            row.add(value);
        }
        return row;
    }

    private static String range(List<Schedule> slots, int from, int to) {
        return slots.get(from).getTimeStart().format(TIME) + "-" + slots.get(to).getTimeEnd().format(TIME);
    }

    @Override
    @Transactional(readOnly = true)
    public List<List<Object>> exportRows(User user) {
        List<Schedule> slots = scheduleService.findAllScheduleSortedByTimeStart();
        Map<String, Integer> order = scheduleService.buildScheduleOrderIndex(slots);
        List<List<Object>> rows = new ArrayList<>();
        visibleLecturers(user).stream()
                .sorted(Comparator.comparing(Lecturer::getName, String.CASE_INSENSITIVE_ORDER))
                .forEach(l -> {
                    List<Object> row = new ArrayList<>(Arrays.asList(
                            l.getId(),
                            l.getName(),
                            l.getCategoryId().getName(),
                            Boolean.TRUE.equals(l.getIsMale()) ? "Male" : "Female",
                            l.getReligion() == null ? "" : l.getReligion().toString(),
                            TransferValues.yesNo(l.getIsInterdiscipline()),
                            TransferValues.yesNo(l.getIsActive()),
                            TransferValues.joinList(activeSpecializations(l).stream().map(Specialization::getName).toList())));
                    Map<Day, List<String>> availability = availabilityIds(l);
                    for (Day day : Day.values()) {
                        row.add(formatRanges(availability.getOrDefault(day, List.of()), slots, order));
                    }
                    rows.add(row);
                });
        return rows;
    }

    private static List<Specialization> activeSpecializations(Lecturer lecturer) {
        return lecturer.getLecturerSpecializations().stream()
                .map(LecturerSpecialization::getSpecializationId)
                .filter(s -> s != null && s.getDeletedAt() == null)
                .toList();
    }

    private static Map<Day, List<String>> availabilityIds(Lecturer lecturer) {
        Map<Day, List<String>> result = new EnumMap<>(Day.class);
        for (LecturerSchedule schedule : lecturer.getLecturerSchedules()) {
            List<String> ids = result.computeIfAbsent(schedule.getDay(), d -> new ArrayList<>());
            for (LecturerScheduleTime time : schedule.getLecturerScheduleTimes()) {
                if (time.getScheduleId() != null && !ids.contains(time.getScheduleId().getId()))
                    ids.add(time.getScheduleId().getId());
            }
        }
        return result;
    }

    /** Slot berurutan digabung menjadi satu rentang "07:00-09:30". */
    static String formatRanges(List<String> scheduleIds, List<Schedule> slots, Map<String, Integer> order) {
        List<Integer> indexes = scheduleIds.stream().map(order::get).filter(i -> i != null).sorted().distinct().toList();
        List<String> ranges = new ArrayList<>();
        int i = 0;
        while (i < indexes.size()) {
            int j = i;
            while (j + 1 < indexes.size() && indexes.get(j + 1) == indexes.get(j) + 1)
                j++;
            ranges.add(slots.get(indexes.get(i)).getTimeStart().format(TIME) + "-"
                    + slots.get(indexes.get(j)).getTimeEnd().format(TIME));
            i = j + 1;
        }
        return String.join(TransferValues.LIST_SEPARATOR, ranges);
    }

    /** Kebalikan formatRanges: rentang jam -> ID slot. Batas rentang harus pas dengan batas slot. */
    static List<String> parseRanges(String cell, List<Schedule> slots, Day day) {
        Set<String> ids = new LinkedHashSet<>();
        for (String part : TransferValues.splitList(cell)) {
            Matcher m = RANGE.matcher(part.trim());
            if (!m.matches())
                throw new IllegalArgumentException(day + ": \"" + part + "\" Is Not A Time Range Like 07:00-09:30"
                        + TransferValues.commaHint(List.of(part)));
            LocalTime start = toTime(m.group(1), m.group(2), day, part);
            LocalTime end = toTime(m.group(3), m.group(4), day, part);
            if (!end.isAfter(start))
                throw new IllegalArgumentException(day + ": \"" + part + "\" Ends Before It Starts");
            if (slots.stream().noneMatch(s -> s.getTimeStart().equals(start)))
                throw new IllegalArgumentException(day + ": No Time Slot Starts At " + start.format(TIME));
            if (slots.stream().noneMatch(s -> s.getTimeEnd().equals(end)))
                throw new IllegalArgumentException(day + ": No Time Slot Ends At " + end.format(TIME));
            slots.stream()
                    .filter(s -> !s.getTimeStart().isBefore(start) && !s.getTimeEnd().isAfter(end))
                    .forEach(s -> ids.add(s.getId()));
        }
        return new ArrayList<>(ids);
    }

    private static LocalTime toTime(String hour, String minute, Day day, String part) {
        int h = Integer.parseInt(hour);
        int m = Integer.parseInt(minute);
        if (h > 23 || m > 59)
            throw new IllegalArgumentException(day + ": \"" + part + "\" Has An Invalid Time");
        return LocalTime.of(h, m);
    }

    @Override
    @Transactional
    public ImportResult importRows(User user, TabularData data) {
        List<Lecturer> all = lecturerService.findAllLecturer();
        Map<String, Lecturer> allById = all.stream().collect(Collectors.toMap(Lecturer::getId, Function.identity()));
        // Nama dosen tidak unik: pencocokan nama hanya di antara dosen yang boleh diubah user.
        NaturalKeyIndex<Lecturer> manageable = new NaturalKeyIndex<>("Lecturer",
                all.stream().filter(l -> canManageCategory(user, l.getCategoryId())).toList(),
                Lecturer::getId, Lecturer::getName);
        Map<String, Category> categories = categoriesByName();
        Map<String, Specialization> specializations = specializationsByName();
        List<Schedule> slots = scheduleService.findAllScheduleSortedByTimeStart();
        boolean hasSpecColumn = data.hasColumn("Specializations");
        DuplicateGuard targets = new DuplicateGuard();

        return execute(data, List.of("Name"), row -> {
            String name = requireName(row, 50);
            String id = row.get("ID");
            Optional<Lecturer> existing;
            if (id != null) {
                Lecturer lecturer = allById.get(id);
                if (lecturer == null)
                    throw new IllegalArgumentException("Lecturer ID \"" + id + "\" Not Found"
                            + " (Clear The ID Column To Create A New Lecturer)");
                existing = Optional.of(lecturer);
            } else {
                existing = manageable.resolve(null, name);
            }
            if (existing.isPresent() && !canManageCategory(user, existing.get().getCategoryId())) {
                Lecturer other = existing.get();
                if (isVisible(user, other))
                    return Plan.skip("Lecturer \"" + other.getName() + "\" Belongs To "
                            + other.getCategoryId().getName() + ", Which You Cannot Edit");
                throw new IllegalArgumentException("Lecturer ID \"" + id + "\" Belongs To "
                        + other.getCategoryId().getName() + ", Which You Cannot Edit");
            }
            existing.ifPresent(l -> targets.check(l.getId(), row.rowNumber(), "Lecturer \"" + l.getName() + "\""));
            if (existing.isEmpty())
                targets.check("new:" + TransferValues.norm(name), row.rowNumber(), "New Lecturer \"" + name + "\"");

            Category category = resolveTargetCategory(user, row, existing, categories);

            Boolean isMale = parseGender(row.get("Gender"));
            if (isMale == null)
                isMale = existing.map(Lecturer::getIsMale)
                        .orElseThrow(() -> new IllegalArgumentException("Gender Cannot Be Empty For A New Lecturer"));
            Religion religion = parseReligion(row.get("Religion"));
            if (religion == null)
                religion = existing.map(Lecturer::getReligion)
                        .orElseThrow(() -> new IllegalArgumentException("Religion Cannot Be Empty For A New Lecturer"));
            boolean isInterdiscipline = boolOr(row, "Interdiscipline", existing.map(Lecturer::getIsInterdiscipline), false);
            boolean isActive = boolOr(row, "Active", existing.map(Lecturer::getIsActive), true);

            List<String> specializationIds = hasSpecColumn
                    ? resolveSpecializationIds(specializations, row.get("Specializations"))
                    : existing.map(l -> activeSpecializations(l).stream().map(Specialization::getId).toList())
                            .orElse(List.of());

            Map<Day, List<String>> current = existing.map(LecturerTransfer::availabilityIds).orElse(Map.of());
            List<LecturerScheduleDTO> schedules = new ArrayList<>();
            for (Day day : Day.values()) {
                List<String> ids = data.hasColumn(day.toString())
                        ? parseRanges(row.get(day.toString()), slots, day)
                        : current.getOrDefault(day, List.of());
                if (!ids.isEmpty())
                    schedules.add(new LecturerScheduleDTO(day.toString(), ids));
            }

            LecturerDTO dto = new LecturerDTO(name, isMale, isInterdiscipline, religion.toString(), category.getId(),
                    specializationIds, schedules);
            dto.checkDTO(isProdi(user));

            if (existing.isPresent()) {
                Lecturer lecturer = existing.get();
                return Plan.update(() -> {
                    lecturerService.editLecturer(lecturer, dto, category, user,
                            specializationService.findAllSpecializationById(specializationIds),
                            scheduleService.findAllScheduleByIdLecturer(schedules));
                    applyActive(lecturer, isActive, user);
                });
            }
            return Plan.create(() -> {
                Lecturer lecturer = lecturerService.createLecturer(dto, category, user,
                        specializationService.findAllSpecializationById(specializationIds),
                        scheduleService.findAllScheduleByIdLecturer(schedules));
                applyActive(lecturer, isActive, user);
            });
        });
    }

    private Category resolveTargetCategory(User user, TabularRow row, Optional<Lecturer> existing,
            Map<String, Category> categories) {
        String categoryName = row.get("Category");
        if (isProdi(user)) {
            Category prodi = user.getProdiId();
            if (categoryName != null && !TransferValues.norm(categoryName).equals(TransferValues.norm(prodi.getName())))
                throw new IllegalArgumentException("Prodi Admins Can Only Import Lecturers Of " + prodi.getName()
                        + " (Got \"" + categoryName + "\")");
            return prodi;
        }
        Category category;
        if (categoryName != null)
            category = resolveCategory(categories, categoryName);
        else if (existing.isPresent())
            category = existing.get().getCategoryId();
        else
            throw new IllegalArgumentException("Category Cannot Be Empty For A New Lecturer");
        if (!canManageCategory(user, category))
            throw new IllegalArgumentException("Category \"" + category.getName() + "\" Not Permitted");
        return category;
    }

    private void applyActive(Lecturer lecturer, boolean isActive, User user) {
        if (Boolean.TRUE.equals(lecturer.getIsActive()) == isActive)
            return;
        if (isActive)
            lecturerService.makeLecturerActive(lecturer, user);
        else
            lecturerService.makeLecturerInactive(lecturer, user);
    }

    static Boolean parseGender(String value) {
        if (value == null)
            return null;
        String v = TransferValues.norm(value);
        if (MALE_WORDS.contains(v))
            return true;
        if (FEMALE_WORDS.contains(v))
            return false;
        throw new IllegalArgumentException("Gender Must Be Male Or Female (Got \"" + value + "\")");
    }

    static Religion parseReligion(String value) {
        if (value == null)
            return null;
        if (Religion.checkExist(value.trim()))
            return Religion.fromString(value.trim());
        Religion alias = RELIGION_ALIASES.get(TransferValues.norm(value));
        if (alias == null)
            throw new IllegalArgumentException("Invalid Religion: " + value);
        return alias;
    }

    private static boolean boolOr(TabularRow row, String column, Optional<Boolean> existing, boolean fallback) {
        Boolean value = TransferValues.parseBoolean(row.get(column), column);
        if (value != null)
            return value;
        return existing.map(Boolean.TRUE::equals).orElse(fallback);
    }
}
