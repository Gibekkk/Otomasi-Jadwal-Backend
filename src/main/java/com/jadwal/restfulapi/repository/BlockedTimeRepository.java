package com.jadwal.restfulapi.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.jadwal.restfulapi.model.BlockedTime;

public interface BlockedTimeRepository extends JpaRepository<BlockedTime, String> {
    Optional<BlockedTime> findByIdAndDeletedAtIsNull(String id);

    List<BlockedTime> findAllByDeletedAtIsNull();

    boolean existsByNameIgnoreCaseAndDeletedAtIsNull(String name);

    boolean existsByNameIgnoreCaseAndDeletedAtIsNullAndIdIsNot(String name, String id);
}
