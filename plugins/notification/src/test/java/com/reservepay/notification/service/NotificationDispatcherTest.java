package com.reservepay.notification.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.reservepay.notification.mapper.OutboxMapper;
import com.reservepay.notification.mapper.PushMapper;
import com.reservepay.notification.model.Notification;
import com.reservepay.notification.model.PushSubscription;
import com.reservepay.notification.service.PushSender.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

class NotificationDispatcherTest {

    private static final PushSubscription PHONE = new PushSubscription(1L, 2L, "phone", "{}", null);
    private static final PushSubscription LAPTOP = new PushSubscription(2L, 2L, "laptop", "{}", null);

    private final OutboxMapper outbox = mock(OutboxMapper.class);
    private final PushMapper push = mock(PushMapper.class);
    private final PushSender sender = mock(PushSender.class);
    private final NotificationDispatcher dispatcher = new NotificationDispatcher(outbox, push, sender);

    @Test
    void 사라진_구독은_지우고_한_기기라도_받으면_끝낸다() {
        dispatch(0, Result.GONE, Result.DELIVERED);
        verify(push).delete(2L, "phone");
        verify(outbox).markNotificationSent(9L);
    }

    @Test
    void 받은_기기가_없으면_세_번까지_다시_보낸다() {
        dispatch(2, Result.RETRY, Result.REJECTED);
        verify(outbox).retryNotification(eq(9L), any());
    }

    @Test
    void 세_번_다시_보내도_안_되면_실패로_남긴다() {
        dispatch(3, Result.RETRY, Result.RETRY);
        verify(outbox).markNotificationFailed(9L);
    }

    private void dispatch(int attempts, Result phone, Result laptop) {
        when(outbox.findPendingNotifications()).thenReturn(List.of(
                new Notification(9L, 2L, "WEBPUSH", "제목", "내용", "PENDING", null, attempts, null)));
        when(push.findByMember(2L)).thenReturn(List.of(PHONE, LAPTOP));
        when(sender.send(eq(PHONE), any(), any(), any())).thenReturn(phone);
        when(sender.send(eq(LAPTOP), any(), any(), any())).thenReturn(laptop);
        dispatcher.dispatch();
    }
}
