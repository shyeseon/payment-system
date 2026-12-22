package com.reservepay.notification.mapper;

import com.reservepay.notification.model.Notification;
import java.time.Instant;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface OutboxMapper {

    void insertNotification(@Param("memberId") Long memberId, @Param("title") String title,
                            @Param("body") String body, @Param("link") String link);

    List<Notification> findPendingNotifications();

    long countPendingNotifications();

    int markNotificationSent(Long id);

    int markNotificationFailed(Long id);

    int retryNotification(@Param("id") Long id, @Param("nextAttemptAt") Instant nextAttemptAt);
}
