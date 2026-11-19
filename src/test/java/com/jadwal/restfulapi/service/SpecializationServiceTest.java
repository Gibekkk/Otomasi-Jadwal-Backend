package com.jadwal.restfulapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.jadwal.restfulapi.model.Specialization;
import com.jadwal.restfulapi.repository.CourseSpecializationRepository;
import com.jadwal.restfulapi.repository.LabSpecializationRepository;
import com.jadwal.restfulapi.repository.LecturerSpecializationRepository;
import com.jadwal.restfulapi.repository.SpecializationRepository;

@ExtendWith(MockitoExtension.class)
class SpecializationServiceTest {

    @Mock private SpecializationRepository specializationRepository;
    @Mock private LecturerSpecializationRepository lecturerSpecializationRepository;
    @Mock private CourseSpecializationRepository courseSpecializationRepository;
    @Mock private LabSpecializationRepository labSpecializationRepository;
    @InjectMocks private SpecializationService specializationService;

    @Test
    @DisplayName("checkNonExistentSpecializations returns only unknown ids, keeping the caller's list intact")
    void nonExistent() {
        Specialization known = new Specialization();
        known.setId("a");
        List<String> requested = List.of("a", "b", "c");
        when(specializationRepository.findAllByIdInAndDeletedAtIsNull(requested)).thenReturn(List.of(known));

        assertThat(specializationService.checkNonExistentSpecializations(requested)).containsExactly("b", "c");
        assertThat(requested).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("deleteSpecialization soft deletes and removes the course, lecturer and lab links")
    void deleteCleansLinks() {
        Specialization specialization = new Specialization();
        when(specializationRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        specializationService.deleteSpecialization(specialization);

        assertThat(specialization.getDeletedAt()).isNotNull();
        verify(lecturerSpecializationRepository).deleteAllBySpecializationId(specialization);
        verify(courseSpecializationRepository).deleteAllBySpecializationId(specialization);
        verify(labSpecializationRepository).deleteAllBySpecializationId(specialization);
    }
}
