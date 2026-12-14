package com.shanyangcode.userservice.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.shanyangcode.userservice.model.entity.UserSession;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import java.util.List;

@Mapper
public interface UserSessionMapper extends BaseMapper<UserSession> {
    @Select("""
            SELECT m.user_id FROM user_session m
            JOIN `session` s ON s.session_id = m.session_id
            WHERE m.session_id = #{sessionId} AND m.status = 0 AND s.status = 0 AND s.type = 1
            """)
    List<Long> activeGroupMembers(@Param("sessionId") Long sessionId);

}