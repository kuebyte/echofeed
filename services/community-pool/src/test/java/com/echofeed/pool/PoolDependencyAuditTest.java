package com.echofeed.pool;

import com.echofeed.pool.constant.PoolRedisKeys;
import com.echofeed.pool.manager.ForwardIndexCacheManager;
import com.echofeed.pool.manager.UserBehaviorCacheManager;
import com.echofeed.pool.mapper.CommunityInvertedIndexMapper;
import com.echofeed.pool.mapper.LiteRankMapper;
import com.echofeed.pool.mapper.PostMapper;
import com.echofeed.pool.mapper.PostScenePinMapper;
import com.echofeed.pool.mapper.PostStatisticsMapper;
import com.echofeed.pool.mapper.PostTagRelationMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 依赖纯净度、Redis Key/Hash 字段契约、XML Mapper 规范与外置 Lua 资源存在性审计测试。
 */
class PoolDependencyAuditTest {

    @Test
    void classpathMustNotContainLettuceOrDruid() {
        assertThatThrownBy(() -> Class.forName("io.lettuce.core.RedisClient"))
                .isInstanceOf(ClassNotFoundException.class);
        assertThatThrownBy(() -> Class.forName("com.alibaba.druid.pool.DruidDataSource"))
                .isInstanceOf(ClassNotFoundException.class);
    }

    @Test
    void redisKeysAndFieldsMustFollowUnifiedContract() {
        assertThat(PoolRedisKeys.invertedIndexNameForScene("discover"))
                .isEqualTo("community:feed:inverted:discover");
        assertThat(PoolRedisKeys.invertedIndexNameForScene("featured"))
                .isEqualTo("community:feed:inverted:featured");
        assertThat(PoolRedisKeys.postHashKey(10086L)).isEqualTo("community:post:10086");
        assertThat(PoolRedisKeys.exposureKey(888L)).isEqualTo("community:post:exposure:888");
        assertThat(PoolRedisKeys.clickKey(888L)).isEqualTo("community:post:click:888");
        assertThat(PoolRedisKeys.dedupKey("view", 888L)).isEqualTo("community:post:view:888");
        assertThat(PoolRedisKeys.dedupKey("finish", 888L)).isEqualTo("community:post:finish:888");
        assertThat(PoolRedisKeys.browseDurationKey("featured", 888L, "20261219"))
                .isEqualTo("community:browse_duration:featured:888:20261219");
        assertThat(PoolRedisKeys.browseDurationTsKey("featured", 888L, "20261219"))
                .isEqualTo("community:browse_duration_ts:featured:888:20261219");
        assertThat(PoolRedisKeys.sessionKey("sid-1")).isEqualTo("community:feed:session:sid-1");

        // 正排字段必须完整保留且包含泛化后的 space_name
        assertThat(PoolRedisKeys.DISCOVER_FORWARD_HASH_FIELDS)
                .contains("space_name", "author_name", "valid_view_uv", "complete_read_uv", "pinned_expire_at")
                .hasSize(24);
    }

    @Test
    void allMappersMustHaveZeroInlineSqlAnnotations() {
        List<Class<?>> mappers = List.of(
                CommunityInvertedIndexMapper.class,
                LiteRankMapper.class,
                PostMapper.class,
                PostScenePinMapper.class,
                PostStatisticsMapper.class,
                PostTagRelationMapper.class
        );
        for (Class<?> mapper : mappers) {
            for (Method method : mapper.getDeclaredMethods()) {
                assertThat(method.getAnnotation(Select.class))
                        .as("%s#%s 不应包含 @Select 注解 SQL", mapper.getSimpleName(), method.getName())
                        .isNull();
                assertThat(method.getAnnotation(Insert.class))
                        .as("%s#%s 不应包含 @Insert 注解 SQL", mapper.getSimpleName(), method.getName())
                        .isNull();
                assertThat(method.getAnnotation(Update.class))
                        .as("%s#%s 不应包含 @Update 注解 SQL", mapper.getSimpleName(), method.getName())
                        .isNull();
                assertThat(method.getAnnotation(Delete.class))
                        .as("%s#%s 不应包含 @Delete 注解 SQL", mapper.getSimpleName(), method.getName())
                        .isNull();
            }
        }
    }

    @Test
    void allXmlMappersMustBeValidAndContainZeroSelectStar() throws Exception {
        List<String> xmlPaths = List.of(
                "mapper/pool/PostMapper.xml",
                "mapper/pool/CommunityInvertedIndexMapper.xml",
                "mapper/pool/LiteRankMapper.xml",
                "mapper/pool/PostStatisticsMapper.xml",
                "mapper/pool/PostTagRelationMapper.xml"
        );
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);

        for (String path : xmlPaths) {
            ClassPathResource resource = new ClassPathResource(path);
            assertThat(resource.exists()).as("XML Mapper 必须存在: %s", path).isTrue();
            String content = resource.getContentAsString(StandardCharsets.UTF_8);
            assertThat(content).contains("<mapper");
            assertThat(content.toUpperCase())
                    .as("%s 严禁出现 SELECT *", path)
                    .doesNotContain("SELECT *");

            try (InputStream in = resource.getInputStream()) {
                assertThat(factory.newDocumentBuilder().parse(in).getDocumentElement().getTagName())
                        .isEqualTo("mapper");
            }
        }

        // 核验 PostStatisticsMapper.xml 完整保留防外键毒丸 VALUES JOIN posts UPSERT 结构
        String statsXml = new ClassPathResource("mapper/pool/PostStatisticsMapper.xml")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(statsXml)
                .contains("INSERT INTO post_statistics")
                .contains("FROM (VALUES")
                .contains("JOIN posts p ON p.id = v.post_id")
                .contains("ON CONFLICT (post_id) DO UPDATE SET");

        // 核验 PostMapper.xml 使用 id > #{afterId} 游标分页且排除大文本 content 字段
        String postXml = new ClassPathResource("mapper/pool/PostMapper.xml")
                .getContentAsString(StandardCharsets.UTF_8);
        assertThat(postXml)
                .contains("listForRecoveryAfterId")
                .contains("id &gt; #{afterId}")
                .doesNotContain("OFFSET")
                .doesNotContain(", content,");
    }

    @Test
    void allExternalLuaScriptsMustExistOnClasspath() throws Exception {
        List<String> scripts = List.of(
                ForwardIndexCacheManager.LUA_FORWARD_REPAIR,
                ForwardIndexCacheManager.LUA_HASH_INCR,
                UserBehaviorCacheManager.LUA_BROWSE_DURATION
        );
        for (String path : scripts) {
            ClassPathResource resource = new ClassPathResource(path);
            assertThat(resource.exists()).as("外置 Lua 脚本必须存在: %s", path).isTrue();
            String content = resource.getContentAsString(StandardCharsets.UTF_8);
            assertThat(content).contains("KEYS[1]");
        }
    }
}
