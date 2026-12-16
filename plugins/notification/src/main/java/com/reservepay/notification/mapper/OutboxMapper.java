package com.reservepay.notification.mapper;

import com.reservepay.notification.model.Notification;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface OutboxMapper {

    void insertNotification(@Param("memberId") Long memberId, @Param("title") String title,
                            @Param("body") String body, @Param("link") String link);

    List<Notification> findPendingNotifications();

    int markNotificationSent(Long id);
}
