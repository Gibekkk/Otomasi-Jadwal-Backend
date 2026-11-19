package com.jadwal.restfulapi.service;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.time.LocalDateTime;

import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.LecturerSpecialization;
import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.LecturerSchedule;
import com.jadwal.restfulapi.model.LecturerScheduleTime;
import com.jadwal.restfulapi.model.User;
import com.jadwal.restfulapi.model.enums.Religion;
import com.jadwal.restfulapi.model.Category;
import com.jadwal.restfulapi.dto.LecturerDTO;
import com.jadwal.restfulapi.repository.LecturerRepository;
import com.jadwal.restfulapi.repository.LecturerSpecializationRepository;
import com.jadwal.restfulapi.wrapper.LecturerScheduleWrapper;
import com.jadwal.restfulapi.repository.LecturerScheduleRepository;
import com.jadwal.restfulapi.repository.LecturerScheduleTimeRepository;

@Service
public class LecturerService {

    @Autowired
    private LecturerRepository lecturerRepository;

    @Autowired
    private LecturerSpecializationRepository lecturerSpecializationRepository;

    @Autowired
    private LecturerScheduleRepository lecturerScheduleRepository;

    @Autowired
    private LecturerScheduleTimeRepository lecturerScheduleTimeRepository;

    public Optional<Lecturer> findLecturerById(String id) {
        return lecturerRepository.findByIdAndDeletedAtIsNull(id);
    }

    public Optional<Lecturer> findLecturerByIdAndCategory(String id, Category category) {
        return lecturerRepository.findByIdAndDeletedAtIsNull(id)
                .filter(lecturer -> lecturer.getCategoryId().equals(category));
    }

    /** Dosen yang terlihat Prodi Admin: milik prodinya ATAU interdisiplin (sama dengan daftar). */
    public Optional<Lecturer> findLecturerByIdAndCategoryAndInterdiscipline(String id, Category category) {
        return findLecturerById(id)
                .filter(lecturer -> Boolean.TRUE.equals(lecturer.getIsInterdiscipline())
                        || (category != null && lecturer.getCategoryId().getId().equals(category.getId())));
    }

    public List<Lecturer> findLecturerByCategoryAndInterdiscipline(Category category) {
        return findAllLecturer()
                .stream()
                .filter(lecturer -> lecturer.getIsInterdiscipline() || lecturer.getCategoryId().equals(category))
                .toList();
    }

    public List<Lecturer> findLecturerByCategory(Category category) {
        return lecturerRepository.findAllByCategoryIdAndDeletedAtIsNull(category);
    }

    public List<Lecturer> findAllLecturer() {
        return lecturerRepository.findAllByDeletedAtIsNull();
    }

    public void deleteLecturer(Lecturer lecturer) {
        lecturer.setDeletedAt(LocalDateTime.now());
        lecturerRepository.save(lecturer);
    }

    public Boolean makeLecturerActive(Lecturer lecturer, User admin) {
        lecturer.setIsActive(true);
        lecturer.setEditedBy(admin);
        lecturer.setUpdatedAt(LocalDateTime.now());
        lecturerRepository.save(lecturer);
        return lecturer.getIsActive();
    }

    public Boolean makeLecturerInactive(Lecturer lecturer, User admin) {
        lecturer.setIsActive(false);
        lecturer.setEditedBy(admin);
        lecturer.setUpdatedAt(LocalDateTime.now());
        lecturerRepository.save(lecturer);
        return lecturer.getIsActive();
    }

    public Lecturer createLecturer(LecturerDTO lecturerDTO, Category category, User admin,
            List<Specialization> specializations, List<LecturerScheduleWrapper> schedules) {
        Lecturer lecturer = new Lecturer();
        lecturer.setName(lecturerDTO.getName());
        lecturer.setIsMale(lecturerDTO.getIsMale());
        lecturer.setIsInterdiscipline(lecturerDTO.getIsInterdiscipline());
        lecturer.setIsActive(true);
        lecturer.setReligion(Religion.fromString(lecturerDTO.getReligion()));
        lecturer.setCategoryId(category);
        lecturer.setCreatedBy(admin);
        lecturer.setEditedBy(admin);
        lecturer.setCreatedAt(LocalDateTime.now());
        lecturer.setUpdatedAt(LocalDateTime.now());
        Lecturer savedLecturer = lecturerRepository.save(lecturer);
        addSpecializations(savedLecturer, specializations);
        addSchedules(savedLecturer, schedules);
        return savedLecturer;
    }

    @Transactional
    public Lecturer editLecturer(Lecturer editedLecturer, LecturerDTO lecturerDTO, Category category, User admin,
            List<Specialization> specializations, List<LecturerScheduleWrapper> schedules) {
        
        editedLecturer.setName(lecturerDTO.getName());
        editedLecturer.setIsMale(lecturerDTO.getIsMale());
        editedLecturer.setIsInterdiscipline(lecturerDTO.getIsInterdiscipline());
        editedLecturer.setReligion(Religion.fromString(lecturerDTO.getReligion()));
        editedLecturer.setCategoryId(category);
        editedLecturer.setEditedBy(admin);
        editedLecturer.setUpdatedAt(LocalDateTime.now());
        Lecturer savedLecturer = lecturerRepository.save(editedLecturer);

        // Koleksi di memori disamakan dengan database (load dulu, lihat CourseService.editCourse).
        Hibernate.initialize(savedLecturer.getLecturerSpecializations());
        savedLecturer.getLecturerSpecializations().clear();
        deleteLecturerSpecializationsByLecturer(savedLecturer);
        addSpecializations(savedLecturer, specializations);
        
        for (LecturerSchedule lecturerSchedule : savedLecturer.getLecturerSchedules()) {
            deleteLecturerScheduleTimesByLecturerSchedule(lecturerSchedule);
            deleteLecturerSchedule(lecturerSchedule);
        }
        
        if (savedLecturer.getLecturerSchedules() != null) {
            savedLecturer.getLecturerSchedules().clear();
        }

        addSchedules(savedLecturer, schedules);
        return savedLecturer;
    }

    private void addSpecializations(Lecturer lecturer, List<Specialization> specializations) {
        for (Specialization specialization : specializations) {
            lecturer.getLecturerSpecializations()
                    .add(lecturerSpecializationRepository.save(new LecturerSpecialization(null, lecturer, specialization)));
        }
    }

    /**
     * Hari tanpa slot dilewati (dulu createLecturer tetap membuat baris hari kosong, sehingga dosen
     * tanpa jam tersedia tercatat sebagai DLB). Entity baru ikut dimasukkan ke koleksi lecturer.
     */
    private void addSchedules(Lecturer lecturer, List<LecturerScheduleWrapper> schedules) {
        for (LecturerScheduleWrapper scheduleWrapper : schedules) {
            if (scheduleWrapper.getSchedules().isEmpty())
                continue;
            LecturerSchedule lecturerSchedule = lecturerScheduleRepository
                    .save(new LecturerSchedule(null, lecturer, scheduleWrapper.getDay(), new HashSet<>()));
            for (Schedule schedule : scheduleWrapper.getSchedules()) {
                lecturerSchedule.getLecturerScheduleTimes()
                        .add(lecturerScheduleTimeRepository.save(new LecturerScheduleTime(null, lecturerSchedule, schedule)));
            }
            lecturer.getLecturerSchedules().add(lecturerSchedule);
        }
    }

    public void deleteLecturerSpecializationsByLecturer(Lecturer lecturer) {
        lecturerSpecializationRepository.deleteAllByLecturerId(lecturer);
    }

    public void deleteLecturerSchedulesByLecturer(Lecturer lecturer) {
        lecturerScheduleRepository.deleteAllByLecturerId(lecturer);
    }

    @Transactional
    public void deleteLecturerSchedule(LecturerSchedule lecturerSchedule) {
        lecturerScheduleRepository.delete(lecturerSchedule);
    }

    public void deleteLecturerScheduleTimesByLecturerSchedule(LecturerSchedule lecturerSchedule) {
        lecturerScheduleTimeRepository.deleteAllByLecturerScheduleId(lecturerSchedule);
    }
}
