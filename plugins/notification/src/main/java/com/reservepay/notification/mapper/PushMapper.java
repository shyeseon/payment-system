package com.reservepay.notification.mapper;

import com.reservepay.notification.model.PushSubscription;
import java.util.List;
import org.apache.ibatis.annotations.Param;

public interface PushMapper {

    void upsert(@Param("memberId") Long memberId, @Param("endpoint") String endpoint, @Param("subJson") String subJson);

    int delete(@Param("memberId") Long memberId, @Param("endpoint") String endpoint);

    List<PushSubscription> findByMember(Long memberId);

    int countByMember(Long memberId);
}
