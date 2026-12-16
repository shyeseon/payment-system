package com.reservepay.payment.mapper;

import com.reservepay.payment.model.PendingEvent;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PaymentEventMapper {

    Long insert(@Param("messageId") String messageId, @Param("paymentKey") String paymentKey,
                @Param("eventType") String eventType, @Param("body") String body);

    List<PendingEvent> findUnprocessed();

    int markProcessed(Long id);
}
