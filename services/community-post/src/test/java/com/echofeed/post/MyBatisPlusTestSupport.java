package com.echofeed.post;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.echofeed.post.entity.ClueEntity;
import com.echofeed.post.entity.EventOutboxEntity;
import com.echofeed.post.entity.PostAdminLogEntity;
import com.echofeed.post.entity.PostEntity;
import com.echofeed.post.entity.PostLikeRecordEntity;
import com.echofeed.post.entity.PostPublishEventOutboxEntity;
import com.echofeed.post.entity.PostPublishTaskEntity;
import com.echofeed.post.entity.PostScenePinEntity;
import com.echofeed.post.entity.PostStatisticsEntity;
import com.echofeed.post.entity.PostTagRelationEntity;
import com.echofeed.post.entity.TagCategoryEntity;
import com.echofeed.post.entity.TagEntity;
import com.echofeed.post.entity.TemplateGroupEntity;
import com.echofeed.post.entity.TemplateItemEntity;
import org.apache.ibatis.builder.MapperBuilderAssistant;

/**
 * 纯 Mockito 单元测试专用的 MyBatis-Plus 实体元数据初始化工具。
 * <p>
 * 脱离 Spring / SqlSessionFactory 启动的单测中构造 {@code LambdaQueryWrapper} / {@code LambdaUpdateWrapper} 时，
 * 需先向 {@link TableInfoHelper} 注册对应实体表信息以构建 Lambda 列缓存。
 */
public final class MyBatisPlusTestSupport {

    private static final MapperBuilderAssistant ASSISTANT =
            new MapperBuilderAssistant(new MybatisConfiguration(), "post-unit-test");

    private static final Class<?>[] CORE_ENTITIES = {
            PostEntity.class,
            PostLikeRecordEntity.class,
            PostScenePinEntity.class,
            PostPublishTaskEntity.class,
            PostPublishEventOutboxEntity.class,
            EventOutboxEntity.class,
            PostStatisticsEntity.class,
            PostTagRelationEntity.class,
            PostAdminLogEntity.class,
            TagCategoryEntity.class,
            TagEntity.class,
            TemplateGroupEntity.class,
            TemplateItemEntity.class,
            ClueEntity.class
    };

    private MyBatisPlusTestSupport() {
    }

    /**
     * 预注册 community-post 核心子域全部实体元数据。
     */
    public static synchronized void initCoreEntityLambdaCache() {
        initEntityLambdaCache(CORE_ENTITIES);
    }

    /**
     * 按需注册指定实体类的 MyBatis-Plus Lambda 列缓存。
     */
    public static synchronized void initEntityLambdaCache(Class<?>... entityClasses) {
        if (entityClasses == null) {
            return;
        }
        for (Class<?> entityClass : entityClasses) {
            if (entityClass != null && TableInfoHelper.getTableInfo(entityClass) == null) {
                TableInfoHelper.initTableInfo(ASSISTANT, entityClass);
            }
        }
    }
}
