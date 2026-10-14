package com.jadwal.restfulapi.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.jadwal.restfulapi.model.Lecture;
import com.jadwal.restfulapi.model.LectureLecturer;
import com.jadwal.restfulapi.model.Lecturer;
import com.jadwal.restfulapi.model.Room;
import com.jadwal.restfulapi.model.Schedule;
import com.jadwal.restfulapi.model.enums.Day;

import java.util.Optional;

import com.jadwal.restfulapi.dto.LectureDTO;
import com.jadwal.restfulapi.model.Course;
import com.jadwal.restfulapi.model.CourseSchedule;
import com.jadwal.restfulapi.model.FreeTable;
import com.jadwal.restfulapi.dto.LectureMergeDTO;
import com.jadwal.restfulapi.dto.LectureSplitDTO;
import com.jadwal.restfulapi.repository.LectureRepository;
import com.jadwal.restfulapi.repository.RoomRepository;
import com.jadwal.restfulapi.repository.ScheduleRepository;
import com.jadwal.restfulapi.repository.FreeTableRepository;
import com.jadwal.restfulapi.repository.CourseScheduleRepository;
import com.jadwal.restfulapi.repository.LectureLecturerRepository;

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

    public List<Lecture> getLectures() {
        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().get();
        return lectureRepository.findAllByTimelineGenerationId(freeTable.getTimelineGenerationId());
    }

    public Optional<Lecture> findLectureById(String lectureId) {
        return lectureRepository.findById(lectureId);
    }

    public ArrayList<Lecture> getLectureSplitsByLecture(Lecture pointedLecture) {
        FreeTable freeTable = freeTableRepository.findFirstByOrderByIdAsc().get();
        List<Lecture> lectures = lectureRepository
                .findAllByTimelineGenerationIdAndIdNot(freeTable.getTimelineGenerationId(), pointedLecture.getId());
        ArrayList<Lecture> lectureSplits = new ArrayList<Lecture>();
        for (Lecture lecture : lectures) {
            CourseSchedule courseSchedule = lecture.getCourseScheduleId();
            Course course = courseSchedule.getCourseId();
            if (course.getId().equals(pointedLecture.getCourseScheduleId().getCourseId().getId())
                    && courseSchedule.getCourseIndex().equals(pointedLecture.getCourseScheduleId().getCourseIndex())
                    && !courseSchedule.getIsLab()) {
                lectureSplits.add(lecture);
            }
        }
        return lectureSplits;
    }

    public Lecture editLecture(Lecture lecture, LectureDTO lectureOnlyDTO, Room room, Lecturer lecturer,
            Schedule schedule) {
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        courseSchedule.setDay(Day.fromString(lectureOnlyDTO.getDay()));
        courseSchedule.setRoomId(room);
        courseSchedule.setScheduleId(schedule);

        LectureLecturer lectureLecturer = lecture.getLectureLecturers().stream()
                .filter(lectureLecturerSelector -> lectureLecturerSelector.getIsMainLecturer()).findFirst().get();
        lectureLecturer.setLecturerId(lecturer);
        lectureLecturerRepository.save(lectureLecturer);

        lecture.setCourseScheduleId(courseScheduleRepository.save(courseSchedule));
        return lectureRepository.save(lecture);
    }

    @Transactional
    public void deleteLecture(Lecture lecture) {
        lectureRepository.delete(lecture);
        courseScheduleRepository.delete(lecture.getCourseScheduleId());
    }

    public Lecture mergeLectures(Lecture lecture, List<LectureMergeDTO> lectureIds) {
        int additionalSks = 0;
        for (LectureMergeDTO lectureMergeDTO : lectureIds) {
            Optional<Lecture> lectureToMerge = findLectureById(lectureMergeDTO.getLectureId());
            if (lectureToMerge.isPresent()) {
                Lecture mergedLecture = lectureToMerge.get();
                if (lecture.getTimelineGenerationId().equals(mergedLecture.getTimelineGenerationId())
                        && lecture.getCourseScheduleId().getCourseId()
                                .equals(mergedLecture.getCourseScheduleId().getCourseId())
                        && lecture.getCourseScheduleId().getCourseIndex()
                                .equals(mergedLecture.getCourseScheduleId().getCourseIndex())
                        && lecture.getCourseScheduleId().getIsLab().equals(mergedLecture.getCourseScheduleId().getIsLab())) {
                    additionalSks += mergedLecture.getCourseScheduleId().getSksCount();
                    deleteLecture(mergedLecture);
                }
                CourseSchedule mergedCourseSchedule = mergedLecture.getCourseScheduleId();
                additionalSks += mergedCourseSchedule.getSksCount();
                deleteLecture(mergedLecture);
            }
        }
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        courseSchedule.setSksCount(courseSchedule.getSksCount() + additionalSks);
        lecture.setCourseScheduleId(courseScheduleRepository.save(courseSchedule));
        return lecture;
    }

    public Lecture splitLectures(Lecture lecture, List<LectureSplitDTO> lectureDatas) {
        int reducedSks = 0;
        for (LectureSplitDTO lectureSplitDTO : lectureDatas) {
            Optional<Schedule> scheduleOpt = scheduleRepository.findById(lectureSplitDTO.getScheduleId());
            Optional<Room> roomOpt = roomRepository.findById(lectureSplitDTO.getRoomId());
            if (scheduleOpt.isEmpty())
                break;
            if (roomOpt.isEmpty())
                break;

            CourseSchedule newCourseSchedule = new CourseSchedule();
            newCourseSchedule.setName(lecture.getCourseScheduleId().getName());
            newCourseSchedule.setCourseIndex(lecture.getCourseScheduleId().getCourseIndex());
            newCourseSchedule.setSksCount(lectureSplitDTO.getSks());
            newCourseSchedule.setIsLab(lecture.getCourseScheduleId().getIsLab());
            newCourseSchedule.setDay(Day.fromString(lectureSplitDTO.getDay()));
            newCourseSchedule.setScheduleId(scheduleOpt.get());
            newCourseSchedule.setCourseId(lecture.getCourseScheduleId().getCourseId());
            newCourseSchedule.setRoomId(roomOpt.get());
            newCourseSchedule = courseScheduleRepository.save(newCourseSchedule);
            Lecture newLecture = new Lecture();
            newLecture.setCourseScheduleId(newCourseSchedule);
            newLecture.setTimelineGenerationId(lecture.getTimelineGenerationId());
            newLecture = lectureRepository.save(newLecture);
            reducedSks += lectureSplitDTO.getSks();
        }
        CourseSchedule courseSchedule = lecture.getCourseScheduleId();
        courseSchedule.setSksCount(courseSchedule.getSksCount() - reducedSks);
        lecture.setCourseScheduleId(courseScheduleRepository.save(courseSchedule));
        return lecture;
    }
}
