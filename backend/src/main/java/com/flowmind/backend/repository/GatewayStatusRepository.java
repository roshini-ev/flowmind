package com.flowmind.backend.repository;

import com.flowmind.backend.model.GatewayStatusEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface GatewayStatusRepository extends JpaRepository<GatewayStatusEntity, String> {

    Optional<GatewayStatusEntity> findTopByOrderByLastSeenAtDesc();
}
