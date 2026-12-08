package com.flowmind.backend.repository;

import com.flowmind.backend.model.NotificationAlertStateEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationAlertStateRepository extends JpaRepository<NotificationAlertStateEntity, String> {
}
