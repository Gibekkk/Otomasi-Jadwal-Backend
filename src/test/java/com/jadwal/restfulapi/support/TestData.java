package com.jadwal.restfulapi.support;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.jadwal.restfulapi.model.AcademicPeriod;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.CourseSpecialization;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.model.LabGroup;
import com.jadwal.restfulapi.model.LabSpecialization;
import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.LecturerSpecialization;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.Session;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.SubMajor;
import com.jadwal.restfulapi.model.TimelineGeneration;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Day;
import com.jadwal.restfulapi.model.enums.Religion;
import com.jadwal.restfulapi.model.enums.Role;
import com.jadwal.restfulapi.repository.AcademicPeriodRepository;
import com.jadwal.restfulapi.repository.BlockedTimeRepository;
import com.jadwal.restfulapi.repository.CategoryRepository;
import com.jadwal.restfulapi.repository.CourseRepository;
import com.jadwal.restfulapi.repository.CourseScheduleRepository;
import com.jadwal.restfulapi.repository.CourseSpecializationRepository;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.LabGroupRepository;
import com.jadwal.restfulapi.repository.LabSpecializationRepository;
import com.jadwal.restfulapi.repository.LectureLecturerRepository;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.repository.LecturerSpecializationRepository;
import com.jadwal.restfulapi.repository.RoomRepository;
import com.jadwal.restfulapi.repository.ScheduleRepository;
import com.jadwal.restfulapi.repository.SessionRepository;
import com.jadwal.restfulapi.repository.SpecializationRepository;
import com.jadwal.restfulapi.repository.SubMajorRepository;
import com.jadwal.restfulapi.repository.TimelineGenerationRepository;
import com.jadwal.restfulapi.repository.UserRepository;
import com.jadwal.restfulapi.util.FixedCategory;
import com.jadwal.restfulapi.util.PasswordHasherMatcher;

/**
 * Pembuat data test bersama (bean Spring, cukup {@code @Autowired TestData data;}).
 * Menggantikan helper persistUser / persistSession yang dulu disalin di tiap test.
 * Semua entity langsung disimpan lewat repository, tanpa melewati controller.
 */
@Component
public class TestData {

    /** Password mentah untuk user yang dibuat dengan {@link #userWithPassword}. */
    public static final String PASSWORD = "Sup3rSecret!";

    @Autowired private UserRepository userRepository;
    @Autowired private SessionRepository sessionRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private CourseRepository courseRepository;
    @Autowired private CourseSpecializationRepository courseSpecializationRepository;
    @Autowired private RoomRepository roomRepository;
    @Autowired private LabGroupRepository labGroupRepository;
    @Autowired private LabSpecializationRepository labSpecializationRepository;
    @Autowired private SpecializationRepository specializationRepository;
    @Autowired private SubMajorRepository subMajorRepository;
    @Autowired private LecturerRepository lecturerRepository;
    @Autowired private LecturerSpecializationRepository lecturerSpecializationRepository;
    @Autowired private ScheduleRepository scheduleRepository;
    @Autowired private TimelineGenerationRepository timelineGenerationRepository;
    @Autowired private CourseScheduleRepository courseScheduleRepository;
    @Autowired private LectureRepository lectureRepository;
    @Autowired private LectureLecturerRepository lectureLecturerRepository;
    @Autowired private FreeTableRepository freeTableRepository;
    @Autowired private AcademicPeriodRepository academicPeriodRepository;
    @Autowired private BlockedTimeRepository blockedTimeRepository;
    @Autowired private PasswordHasherMatcher passwordHasherMatcher;

    // ------------------------------------------------------------ users

    public User user(Role role, String username, Category prodi) {
        User user = new User();
        user.setUsername(username);
        user.setPassword("irrelevant-for-these-tests");
        user.setName("Test " + username);
        user.setRole(role);
        user.setProdiId(prodi);
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        return userRepository.save(user);
    }

    public User user(Role role, String username) {
        return user(role, username, null);
    }

    /** User yang bisa login lewat /auth/login dengan {@link #PASSWORD}. */
    public User userWithPassword(Role role, String username, Category prodi) {
        User user = user(role, username, prodi);
        user.setPassword(passwordHasherMatcher.hashPassword(PASSWORD));
        return userRepository.save(user);
    }

    public String token(User user) {
        Session session = new Session();
        session.setUserId(user);
        session.setCreatedAt(LocalDateTime.now());
        session.setLastSeenAt(LocalDateTime.now());
        return sessionRepository.save(session).getId();
    }

    /** User baru + token-nya sekaligus. */
    public String tokenFor(Role role, String username, Category prodi) {
        return token(user(role, username, prodi));
    }

    // ------------------------------------------------------- categories

    /** Kategori yang merupakan prodi. */
    public Category category(String name, User by) {
        return category(name, true, by);
    }

    public Category category(String name, boolean isProdi, User by) {
        Category category = new Category();
        category.setName(name);
        category.setIsProdi(isProdi);
        category.setCreatedBy(by);
        category.setEditedBy(by);
        category.setCreatedAt(LocalDateTime.now());
        category.setUpdatedAt(LocalDateTime.now());
        return categoryRepository.save(category);
    }

    /** Kategori tetap (Umum / Entrepreneurship) yang dibuat DataSeeder. */
    public Category fixedCategory(String name) {
        return categoryRepository.findAllByNameIgnoreCase(name).stream()
                .filter(c -> c.getDeletedAt() == null && c.getName().equals(name))
                .findFirst().orElseThrow();
    }

    public Category umum() {
        return fixedCategory(FixedCategory.UMUM);
    }

    public SubMajor subMajor(String name, Category category, User by) {
        SubMajor subMajor = new SubMajor();
        subMajor.setName(name);
        subMajor.setCategoryId(category);
        subMajor.setCreatedBy(by);
        subMajor.setEditedBy(by);
        subMajor.setCreatedAt(LocalDateTime.now());
        subMajor.setUpdatedAt(LocalDateTime.now());
        return subMajorRepository.save(subMajor);
    }

    // ---------------------------------------------------- master data

    public Specialization specialization(String name, User by) {
        Specialization specialization = new Specialization();
        specialization.setName(name);
        specialization.setCreatedBy(by);
        specialization.setEditedBy(by);
        specialization.setCreatedAt(LocalDateTime.now());
        specialization.setUpdatedAt(LocalDateTime.now());
        return specializationRepository.save(specialization);
    }

    public Course course(String name, int sks, boolean isLab, Category category, User by) {
        Course course = new Course();
        course.setName(name);
        course.setSksCount(sks);
        course.setSemester(1);
        course.setLecturerCount(1);
        course.setCapacity(30);
        course.setIsInterdiscipline(false);
        course.setIsOdd(true);
        course.setIsActive(true);
        course.setIsLab(isLab);
        course.setCategoryId(category);
        course.setCreatedBy(by);
        course.setEditedBy(by);
        course.setCreatedAt(LocalDateTime.now());
        course.setUpdatedAt(LocalDateTime.now());
        return courseRepository.save(course);
    }

    public Course interdisciplineCourse(String name, Category category, User by) {
        Course course = course(name, 2, false, category, by);
        course.setIsInterdiscipline(true);
        return courseRepository.save(course);
    }

    public void link(Course course, Specialization specialization) {
        courseSpecializationRepository.save(new CourseSpecialization(null, course, specialization));
    }

    public Room room(String name, User by) {
        return room(name, 40, null, by);
    }

    public Room room(String name, int capacity, LabGroup lab, User by) {
        Room room = new Room();
        room.setName(name);
        room.setCapacity(capacity);
        room.setLabGroupId(lab);
        room.setCreatedBy(by);
        room.setEditedBy(by);
        room.setCreatedAt(LocalDateTime.now());
        room.setUpdatedAt(LocalDateTime.now());
        return roomRepository.save(room);
    }

    public LabGroup lab(String name, User by, Specialization... specializations) {
        LabGroup lab = new LabGroup();
        lab.setName(name);
        lab.setCreatedBy(by);
        lab.setEditedBy(by);
        lab.setCreatedAt(LocalDateTime.now());
        lab.setUpdatedAt(LocalDateTime.now());
        lab = labGroupRepository.save(lab);
        for (Specialization specialization : specializations)
            labSpecializationRepository.save(new LabSpecialization(null, lab, specialization));
        return lab;
    }

    public Lecturer lecturer(String name, Category category, User by) {
        Lecturer lecturer = new Lecturer();
        lecturer.setName(name);
        lecturer.setIsMale(true);
        lecturer.setIsActive(true);
        lecturer.setIsInterdiscipline(false);
        lecturer.setReligion(Religion.ISLAM);
        lecturer.setCategoryId(category);
        lecturer.setCreatedBy(by);
        lecturer.setEditedBy(by);
        lecturer.setCreatedAt(LocalDateTime.now());
        lecturer.setUpdatedAt(LocalDateTime.now());
        return lecturerRepository.save(lecturer);
    }

    public Lecturer interdisciplineLecturer(String name, Category category, User by) {
        Lecturer lecturer = lecturer(name, category, by);
        lecturer.setIsInterdiscipline(true);
        return lecturerRepository.save(lecturer);
    }

    public void link(Lecturer lecturer, Specialization specialization) {
        lecturerSpecializationRepository.save(new LecturerSpecialization(null, lecturer, specialization));
    }

    // --------------------------------------------------- academic period

    public AcademicPeriod academicPeriod(int academicYear, boolean isOdd, User by) {
        AcademicPeriod period = new AcademicPeriod();
        period.setAcademicYear(academicYear);
        period.setIsOdd(isOdd);
        period.setCreatedBy(by);
        period.setEditedBy(by);
        period.setCreatedAt(LocalDateTime.now());
        period.setUpdatedAt(LocalDateTime.now());
        return academicPeriodRepository.save(period);
    }

    // ------------------------------------------------------- blocked time

    public com.jadwal.restfulapi.model.BlockedTime blockedTime(String name, Schedule start, Schedule end, User by,
            com.jadwal.restfulapi.model.enums.Day... days) {
        com.jadwal.restfulapi.model.BlockedTime blockedTime = new com.jadwal.restfulapi.model.BlockedTime();
        blockedTime.setName(name);
        blockedTime.getDays().addAll(java.util.List.of(days));
        blockedTime.setStartScheduleId(start);
        blockedTime.setEndScheduleId(end);
        blockedTime.setCreatedBy(by);
        blockedTime.setEditedBy(by);
        blockedTime.setCreatedAt(LocalDateTime.now());
        blockedTime.setUpdatedAt(LocalDateTime.now());
        return blockedTimeRepository.save(blockedTime);
    }

    // --------------------------------------------------------- timeline

    public TimelineGeneration timelineGeneration(User by) {
        TimelineGeneration timelineGeneration = new TimelineGeneration();
        timelineGeneration.setAcademicYear(2026);
        timelineGeneration.setIsOdd(true);
        timelineGeneration.setGeneratedBy(by);
        return timelineGenerationRepository.save(timelineGeneration);
    }

    /** Slot jadwal (di-seed DataSeeder: 07:30 .. 16:40, 50 menit) urut timeStart. */
    public List<Schedule> sortedSchedules() {
        return scheduleRepository.findAll().stream()
                .sorted(Comparator.comparing(Schedule::getTimeStart))
                .toList();
    }

    /**
     * Satu sesi timeline: course_schedule + lecture (+ dosen utama kalau
     * mainLecturer tidak null).
     */
    public Lecture lecture(TimelineGeneration timelineGeneration, Course course, String courseIndex, boolean isLab,
            int sks, Day day, Schedule start, Room room, Lecturer mainLecturer) {
        CourseSchedule courseSchedule = new CourseSchedule();
        courseSchedule.setName(course.getName() + " " + courseIndex);
        courseSchedule.setCourseIndex(courseIndex);
        courseSchedule.setSksCount(sks);
        courseSchedule.setIsLab(isLab);
        courseSchedule.setDay(day);
        courseSchedule.setScheduleId(start);
        courseSchedule.setCourseId(course);
        courseSchedule.setRoomId(room);
        courseSchedule = courseScheduleRepository.save(courseSchedule);

        Lecture lecture = new Lecture();
        lecture.setCourseScheduleId(courseSchedule);
        lecture.setTimelineGenerationId(timelineGeneration);
        lecture = lectureRepository.save(lecture);

        if (mainLecturer != null) {
            LectureLecturer lectureLecturer = new LectureLecturer();
            lectureLecturer.setIsMainLecturer(true);
            lectureLecturer.setLecturerId(mainLecturer);
            lectureLecturer.setLectureId(lecture);
            lectureLecturerRepository.save(lectureLecturer);
        }
        return lecture;
    }

    public LectureLecturer coLecturer(Lecture lecture, Lecturer lecturer) {
        LectureLecturer lectureLecturer = new LectureLecturer();
        lectureLecturer.setIsMainLecturer(false);
        lectureLecturer.setLecturerId(lecturer);
        lectureLecturer.setLectureId(lecture);
        return lectureLecturerRepository.save(lectureLecturer);
    }

    /** Jadikan timeline ini yang tampil, dan pastikan tidak sedang generate. */
    public FreeTable activateTimeline(TimelineGeneration timelineGeneration) {
        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        freeTable.setIsGenerating(false);
        freeTable.setSecretKey(null);
        freeTable.setTimelineGenerationId(timelineGeneration);
        freeTable.setPreviousTimelineGenerationId(null);
        return freeTableRepository.save(freeTable);
    }

    public FreeTable setGenerating(boolean isGenerating) {
        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().orElseThrow();
        freeTable.setIsGenerating(isGenerating);
        return freeTableRepository.save(freeTable);
    }
}
