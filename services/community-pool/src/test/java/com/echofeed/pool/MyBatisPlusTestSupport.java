package com.echofeed.pool;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.apache.ibatis.builder.MapperBuilderAssistant;

/**
 * 纯 Mockito 单元测试专用的 MyBatis-Plus 实体元信息初始化工具。
 * <p>
 * 脱离 Spring / SqlSessionFactory 启动的单测中构造 {@code LambdaQueryWrapper} 时，
 * 需要先向 {@link TableInfoHelper} 注册对应实体元数据以构建 Lambda 列缓存。
 */
final class MyBatisPlusTestSupport {

    private static final MapperBuilderAssistant ASSISTANT =
            new MapperBuilderAssistant(new MybatisConfiguration(), "pool-unit-test");

    private MyBatisPlusTestSupport() {
    }

    static synchronized void initEntityLambdaCache(Class<?>... entityClasses) {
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
