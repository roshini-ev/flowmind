package com.flowmind.backend.repository;

import com.flowmind.backend.model.NotificationSettingsEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationSettingsRepository extends JpaRepository<NotificationSettingsEntity, Long> {
}
