package com.moredr.reviewcheck.usage;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

@Mapper
public interface UsageLogMapper {

    /** 사용 기록 한 줄 저장. created_at 은 DB 기본값(현재 시각)으로 채운다. */
    @Insert("""
        INSERT INTO usage_log (email, client_ip, action, repo_url)
        VALUES (#{email}, #{clientIp}, #{action}, #{repoUrl})
        """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    void insert(UsageLog usageLog);

    /** 이 이메일이 since 이후에 action 을 몇 번 했는지 센다. (이메일별 하루 한도 계산용) */
    @Select("""
        SELECT COUNT(*) FROM usage_log
        WHERE email = #{email} AND action = #{action} AND created_at >= #{since}
        """)
    int countSince(@Param("email") String email,
                   @Param("action") String action,
                   @Param("since") LocalDateTime since);
}
