package com.jadwal.restfulapi.transfer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.dto.CourseDTO;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.CourseSpecialization;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.SubMajor;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.service.CourseService;
import com.jadwal.restfulapi.util.FixedCategory;

@Component
public class CourseTransfer extends AbstractEntityTransfer {

    static final int MIN_SKS = 1, MAX_SKS = 4;
    static final int MIN_LECTURERS = 1, MAX_LECTURERS = 3;
    static final int MIN_CAPACITY = 5, MAX_CAPACITY = 300;

    private static final List<ColumnSpec> COLUMNS = List.of(
            new ColumnSpec("ID", "Leave empty for new rows. Filled in by export; used to rename an existing course."),
            new ColumnSpec("Name", "Required. Max 50 characters. Course names are unique: a row whose name already exists updates that course."),
            new ColumnSpec("Category", "Prodi / category name. Required for new courses (ignored for Prodi Admins: always your own prodi). NTHUM Admins: Umum or Entrepreneurship only."),
            new ColumnSpec("Sub Major", "Name of a sub major of the course's category, or empty for none."),
            new ColumnSpec("SKS", "Whole number " + MIN_SKS + "-" + MAX_SKS + ". Required for new courses."),
            new ColumnSpec("Lecturer Count", "Whole number " + MIN_LECTURERS + "-" + MAX_LECTURERS + ". Default 1."),
            new ColumnSpec("Capacity", "Whole number " + MIN_CAPACITY + "-" + MAX_CAPACITY + ". Required for new courses."),
            new ColumnSpec("Odd Semester", "Yes = odd (ganjil) semester, No = even (genap). Required for new courses."),
            new ColumnSpec("Lab", "Yes / No. Default No."),
            new ColumnSpec("Interdiscipline", "Yes / No. Default No."),
            new ColumnSpec("Active", "Yes / No. Default Yes."),
            new ColumnSpec("Specializations", "Specialization names, e.g. \"Web Development; Software Engineering\". "
                    + TransferValues.LIST_GUIDE + " Empty = none."));

    @Autowired
    private CourseService courseService;

    @Override
    public String key() {
        return "course";
    }

    @Override
    public String sheetName() {
        return "Courses";
    }

    @Override
    public List<ColumnSpec> columns() {
        return COLUMNS;
    }

    @Override
    public boolean canExport(User user) {
        return isSuper(user) || isBaa(user) || isProdi(user) || isNtHum(user);
    }

    @Override
    public boolean canImport(User user) {
        // Prodi Admin tanpa prodi tidak punya kategori tujuan.
        return canExport(user) && !(isProdi(user) && user.getProdiId() == null);
    }

    private boolean isVisible(User user, Course course) {
        if (isProdi(user))
            return Boolean.TRUE.equals(course.getIsInterdiscipline()) || canManageCategory(user, course.getCategoryId());
        if (isNtHum(user))
            return Boolean.TRUE.equals(course.getIsInterdiscipline()) || FixedCategory.isFixed(course.getCategoryId());
        return true;
    }

    /** Sama dengan GET /course per role. */
    private List<Course> visibleCourses(User user) {
        if (isProdi(user))
            return courseService.findCourseByCategoryAndInterdiscipline(user.getProdiId());
        if (isNtHum(user))
            return courseService.findAllCourse().stream()
                    .filter(c -> Boolean.TRUE.equals(c.getIsInterdiscipline()) || FixedCategory.isFixed(c.getCategoryId()))
                    .toList();
        return courseService.findAllCourse();
    }

    @Override
    public List<Object> exampleRow(User user) {
        boolean nthum = isNtHum(user);
        return List.of(TransferValues.EXAMPLE_MARKER, nthum ? "Entrepreneurship Basics" : "Web Programming", exampleCategory(user),
                nthum ? "" : "Full-Stack Design", 3, 1, 40, "Yes", "No", "No", "Yes",
                "Web Development; Software Engineering");
    }

    @Override
    @Transactional(readOnly = true)
    public List<List<Object>> exportRows(User user) {
        List<List<Object>> rows = new ArrayList<>();
        visibleCourses(user).stream()
                .sorted(Comparator.comparing(Course::getName, String.CASE_INSENSITIVE_ORDER))
                .forEach(c -> rows.add(java.util.Arrays.asList(
                        c.getId(),
                        c.getName(),
                        c.getCategoryId().getName(),
                        Optional.ofNullable(c.getSubMajorId()).filter(s -> s.getDeletedAt() == null)
                                .map(SubMajor::getName).orElse(""),
                        c.getSksCount(),
                        c.getLecturerCount(),
                        c.getCapacity(),
                        TransferValues.yesNo(c.getIsOdd()),
                        TransferValues.yesNo(c.getIsLab()),
                        TransferValues.yesNo(c.getIsInterdiscipline()),
                        TransferValues.yesNo(c.getIsActive()),
                        TransferValues.joinList(activeSpecializations(c).stream().map(Specialization::getName).toList()))));
        return rows;
    }

    private static List<Specialization> activeSpecializations(Course course) {
        return course.getCourseSpecializations().stream()
                .map(CourseSpecialization::getSpecializationId)
                .filter(s -> s != null && s.getDeletedAt() == null)
                .toList();
    }

    @Override
    @Transactional
    public ImportResult importRows(User user, TabularData data) {
        NaturalKeyIndex<Course> index = new NaturalKeyIndex<>("Course", courseService.findAllCourse(),
                Course::getId, Course::getName);
        Map<String, Category> categories = categoriesByName();
        Map<String, Specialization> specializations = specializationsByName();
        Map<String, Map<String, SubMajor>> subMajorsByCategory = new HashMap<>();
        boolean hasSubMajorColumn = data.hasColumn("Sub Major");
        boolean hasSpecColumn = data.hasColumn("Specializations");
        DuplicateGuard targets = new DuplicateGuard();
        DuplicateGuard names = new DuplicateGuard();

        return execute(data, List.of("Name"), row -> {
            String name = requireName(row, 50);
            Optional<Course> existing = index.resolve(row.get("ID"), name);
            if (existing.isPresent() && !canManageCategory(user, existing.get().getCategoryId())) {
                Course other = existing.get();
                // Baris yang memang ikut ter-export (mis. interdisiplin prodi lain) dilewati; selain itu
                // user sedang mencoba membuat / mengubah mata kuliah yang bukan miliknya -> error.
                if (isVisible(user, other))
                    return Plan.skip("Course \"" + other.getName() + "\" Belongs To "
                            + other.getCategoryId().getName() + ", Which You Cannot Edit");
                throw new IllegalArgumentException("Course Name \"" + other.getName()
                        + "\" Is Already Used In " + other.getCategoryId().getName());
            }
            if (index.isNameTakenByOther(name, existing.orElse(null)))
                throw new IllegalArgumentException("Name \"" + name + "\" Already Exist");
            existing.ifPresent(c -> targets.check(c.getId(), row.rowNumber(), "Course \"" + c.getName() + "\""));
            names.check(TransferValues.norm(name), row.rowNumber(), "Name \"" + name + "\"");

            Category category = resolveTargetCategory(user, row, existing, categories);

            int sks = valueOrExisting(TransferValues.parseInt(row.get("SKS"), "SKS"),
                    existing.map(Course::getSksCount), "SKS", existing.isPresent());
            TransferValues.requireRange(sks, MIN_SKS, MAX_SKS, "SKS");
            int lecturerCount = Optional.ofNullable(TransferValues.parseInt(row.get("Lecturer Count"), "Lecturer Count"))
                    .orElse(existing.map(Course::getLecturerCount).orElse(1));
            TransferValues.requireRange(lecturerCount, MIN_LECTURERS, MAX_LECTURERS, "Lecturer Count");
            int capacity = valueOrExisting(TransferValues.parseInt(row.get("Capacity"), "Capacity"),
                    existing.map(Course::getCapacity), "Capacity", existing.isPresent());
            TransferValues.requireRange(capacity, MIN_CAPACITY, MAX_CAPACITY, "Capacity");
            boolean isOdd = valueOrExisting(TransferValues.parseBoolean(row.get("Odd Semester"), "Odd Semester"),
                    existing.map(Course::getIsOdd), "Odd Semester", existing.isPresent());
            boolean isLab = boolOr(row, "Lab", existing.map(Course::getIsLab), false);
            boolean isInterdiscipline = boolOr(row, "Interdiscipline", existing.map(Course::getIsInterdiscipline), false);
            boolean isActive = boolOr(row, "Active", existing.map(Course::getIsActive), true);

            SubMajor subMajor;
            if (hasSubMajorColumn) {
                String subMajorName = TransferValues.blankIfDash(row.get("Sub Major"));
                if (subMajorName == null) {
                    subMajor = null;
                } else {
                    subMajor = subMajorsByCategory.computeIfAbsent(category.getId(),
                            id -> categoryService.findAllSubMajorsByCategory(category).stream()
                                    .collect(Collectors.toMap(s -> TransferValues.norm(s.getName()), s -> s, (a, b) -> a)))
                            .get(TransferValues.norm(subMajorName));
                    if (subMajor == null)
                        throw new IllegalArgumentException("Sub Major \"" + subMajorName + "\" Not Found In "
                                + category.getName());
                }
            } else {
                subMajor = existing.map(Course::getSubMajorId)
                        .filter(s -> s.getDeletedAt() == null && s.getCategoryId().getId().equals(category.getId()))
                        .orElse(null);
            }

            List<String> specializationIds = hasSpecColumn
                    ? resolveSpecializationIds(specializations, row.get("Specializations"))
                    : existing.map(c -> activeSpecializations(c).stream().map(Specialization::getId).toList())
                            .orElse(List.of());

            CourseDTO dto = new CourseDTO(name, sks, lecturerCount, capacity, isInterdiscipline, isOdd, isLab,
                    category.getId(), subMajor == null ? null : subMajor.getId(), specializationIds);
            dto.checkDTO(isProdi(user));

            if (existing.isPresent()) {
                Course course = existing.get();
                return Plan.update(() -> {
                    courseService.editCourse(course, dto, category, user,
                            specializationService.findAllSpecializationById(specializationIds),
                            Optional.ofNullable(subMajor));
                    applyActive(course, isActive);
                });
            }
            return Plan.create(() -> {
                Course course = courseService.createCourse(dto, category, user,
                        specializationService.findAllSpecializationById(specializationIds),
                        Optional.ofNullable(subMajor));
                applyActive(course, isActive);
            });
        });
    }

    private Category resolveTargetCategory(User user, TabularRow row, Optional<Course> existing,
            Map<String, Category> categories) {
        String categoryName = row.get("Category");
        if (isProdi(user)) {
            Category prodi = user.getProdiId();
            if (categoryName != null && !TransferValues.norm(categoryName).equals(TransferValues.norm(prodi.getName())))
                throw new IllegalArgumentException("Prodi Admins Can Only Import Courses Of " + prodi.getName()
                        + " (Got \"" + categoryName + "\")");
            return prodi;
        }
        Category category;
        if (categoryName != null)
            category = resolveCategory(categories, categoryName);
        else if (existing.isPresent())
            category = existing.get().getCategoryId();
        else
            throw new IllegalArgumentException("Category Cannot Be Empty For A New Course");
        if (!canManageCategory(user, category))
            throw new IllegalArgumentException("Category \"" + category.getName() + "\" Not Permitted");
        return category;
    }

    private void applyActive(Course course, boolean isActive) {
        if (Boolean.TRUE.equals(course.getIsActive()) == isActive)
            return;
        if (isActive)
            courseService.makeCourseActive(course);
        else
            courseService.makeCourseInactive(course);
    }

    private static <T> T valueOrExisting(T value, Optional<T> existing, String column, boolean isUpdate) {
        if (value != null)
            return value;
        return existing.orElseThrow(() -> new IllegalArgumentException(
                column + " Cannot Be Empty" + (isUpdate ? "" : " For A New Course")));
    }

    private static boolean boolOr(TabularRow row, String column, Optional<Boolean> existing, boolean fallback) {
        Boolean value = TransferValues.parseBoolean(row.get(column), column);
        if (value != null)
            return value;
        return existing.map(Boolean.TRUE::equals).orElse(fallback);
    }
}
