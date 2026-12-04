package com.flowmind.backend.repository;

import com.flowmind.backend.model.SensorReadingEntity;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface SensorReadingRepository extends JpaRepository<SensorReadingEntity, Long> {

    Optional<SensorReadingEntity> findTopByOrderByRecordedAtDescIdDesc();

    List<SensorReadingEntity> findByRecordedAtAfterOrderByRecordedAtDescIdDesc(Instant since, Pageable pageable);

    List<SensorReadingEntity> findAllByOrderByRecordedAtDescIdDesc(Pageable pageable);
}
