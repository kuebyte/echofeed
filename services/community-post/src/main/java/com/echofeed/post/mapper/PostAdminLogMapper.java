package com.echofeed.post.mapper;

import com.echofeed.post.entity.PostAdminLogEntity;
import org.apache.ibatis.annotations.Mapper;

/**
 * 帖子运营审计日志写入 Mapper（零 DDL 复用 {@code tbl_community_comment_admin_logs}，SQL 见 {@code mapper/post/PostAdminLogMapper.xml}）。
 */
@Mapper
public interface PostAdminLogMapper {

    int insertPostAdminLog(PostAdminLogEntity entity);
}
