package com.reservepay.push;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PushMapper {

    record Subscription(Long id, Long memberId, String endpoint, String subJson, java.time.Instant createdAt) {}

    @Insert("""
            INSERT INTO push_subscription(member_id, endpoint, sub_json) VALUES (#{memberId}, #{endpoint}, #{subJson}::jsonb)
            ON CONFLICT (endpoint) DO UPDATE SET member_id = #{memberId}, sub_json = #{subJson}::jsonb
            """)
    void upsert(@Param("memberId") Long memberId, @Param("endpoint") String endpoint, @Param("subJson") String subJson);

    @Delete("DELETE FROM push_subscription WHERE member_id = #{memberId} AND endpoint = #{endpoint}")
    int delete(@Param("memberId") Long memberId, @Param("endpoint") String endpoint);

    @Select("SELECT * FROM push_subscription WHERE member_id = #{memberId}")
    List<Subscription> findByMember(Long memberId);

    @Select("SELECT count(*) FROM push_subscription WHERE member_id = #{memberId}")
    int countByMember(Long memberId);
}
