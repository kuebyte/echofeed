package com.echofeed.gateway.manager;

import com.echofeed.gateway.config.DynamicGatewayConfig;
import com.echofeed.gateway.config.GatewayDynamicConfigService;
import com.echofeed.gateway.constant.CommunityConstants;
import com.echofeed.gateway.converter.FeedCardConverter;
import com.echofeed.gateway.converter.FeedCardConverterImpl;
import com.echofeed.gateway.model.ActiveScenePin;
import com.echofeed.gateway.model.EntryNacosConfig;
import com.echofeed.gateway.model.PostProjection;
import com.echofeed.gateway.model.RecalledPost;
import com.echofeed.gateway.model.ScoreComponents;
import com.echofeed.gateway.model.ScoredPost;
import com.echofeed.gateway.model.ScoringWeights;
import com.echofeed.gateway.vo.EntryVO;
import com.echofeed.gateway.vo.FeaturedFeedCardVO;
import com.echofeed.gateway.vo.FeedCardVO;
import com.echofeed.gateway.vo.PostAuthorVO;
import com.echofeed.gateway.vo.PostTagVO;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 精排打分、RRF 融合、多场景置顶合并、匿名安全校验及强类型卡片 Jackson 序列化单元测试（全量 {@code Set<Long>} 语义）。
 */
class FeedRankingAndAssemblerTest {

    private final FeedCardConverter converter = new FeedCardConverterImpl();
    private final FeedRankingManager rankingManager = new FeedRankingManager(converter);
    private final FeedCardAssembler assembler = new FeedCardAssembler(
            null, converter, GatewayDynamicConfigService.inMemory(DynamicGatewayConfig.defaults()));
    private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

    @Test
    void discoverScoringCoversPinRecentNoClickReadAndQualityRecall() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        ScoringWeights w = ScoringWeights.defaults();

        PostProjection recentPinned = basePost(1L, now.minusSeconds(3600).getEpochSecond());
        recentPinned.setPinned(true);
        recentPinned.setPinExpireAt(now.plusSeconds(3600).getEpochSecond());
        ScoreComponents c1 = rankingManager.scoreDiscover(recentPinned, now, Set.of(), Set.of(), w);
        assertThat(c1.base()).isEqualTo(50);
        assertThat(c1.pinBonus()).isEqualTo(200);
        assertThat(c1.recentBonus()).isEqualTo(100);
        assertThat(c1.qualityRecall()).isEqualTo(0.0);
        assertThat(c1.finalScore()).isCloseTo(350.0, within(1e-6));

        PostProjection qualityOld = basePost(2L, now.minusSeconds(10 * 86400L).getEpochSecond());
        qualityOld.setValidView(50);
        qualityOld.setRealLikeCount(10);
        qualityOld.setFinishReadCount(25);
        ScoreComponents c2 = rankingManager.scoreDiscover(qualityOld, now, Set.of(), Set.of(2L), w);
        assertThat(c2.recentBonus()).isEqualTo(0);
        assertThat(c2.noClickPenalty()).isEqualTo(-80);
        assertThat(c2.qualityRecall()).isCloseTo(8.2, within(1e-6));
        assertThat(c2.finalScore()).isCloseTo(-21.8, within(1e-6));

        // 已读帖强制沉底（read_penalty=-500），不再叠加 noClickPenalty 与 qualityRecall
        ScoreComponents cRead = rankingManager.scoreDiscover(qualityOld, now, Set.of(2L), Set.of(2L), w);
        assertThat(cRead.readPenalty()).isEqualTo(-500);
        assertThat(cRead.noClickPenalty()).isEqualTo(0);
        assertThat(cRead.qualityRecall()).isEqualTo(0.0);
        assertThat(cRead.finalScore()).isCloseTo(-450.0, within(1e-6));
    }

    @Test
    void rrfMergeAndSceneRankingTieBreakersAreDeterministic() {
        List<Long> merged = rankingManager.rrfMerge(List.of(
                List.of(new RecalledPost(10L, 1), new RecalledPost(20L, 2)),
                List.of(new RecalledPost(20L, 1), new RecalledPost(30L, 2))
        ), 60);
        assertThat(merged).containsExactly(20L, 10L, 30L);

        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        PostProjection a = basePost(100L, now.minusSeconds(100).getEpochSecond());
        a.setRealLikeCount(5);
        PostProjection b = basePost(200L, now.minusSeconds(100).getEpochSecond());
        b.setRealLikeCount(10);

        List<ScoredPost> featuredRanked = rankingManager.rank(
                CommunityConstants.SCENE_FEATURED, now, List.of(a, b), Set.of(), Set.of(), ScoringWeights.defaults());
        assertThat(featuredRanked).extracting(sp -> sp.post().getId()).containsExactly(200L, 100L);
    }

    @Test
    void mergeDiscoverPinsClearsStalePinsAndExtractsFirstActiveStrongPin() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        PostProjection p1 = basePost(1L, now.minusSeconds(100).getEpochSecond());
        p1.setPinned(true);
        p1.setPinExpireAt(now.plusSeconds(1000).getEpochSecond());
        PostProjection p2 = basePost(2L, now.minusSeconds(200).getEpochSecond());
        PostProjection p3 = basePost(3L, now.minusSeconds(300).getEpochSecond());

        ActiveScenePin expiredStrong = new ActiveScenePin(1L, CommunityConstants.SCENE_PIN_TYPE_STRONG, 0L, now.minusSeconds(10).getEpochSecond());
        ActiveScenePin activeStrong = new ActiveScenePin(2L, CommunityConstants.SCENE_PIN_TYPE_STRONG, 0L, now.plusSeconds(3600).getEpochSecond());
        ActiveScenePin activeQuality = new ActiveScenePin(3L, CommunityConstants.SCENE_PIN_TYPE_QUALITY, 0L, now.plusSeconds(3600).getEpochSecond());

        FeedRankingManager.PinMergeResult result = rankingManager.mergeDiscoverPins(
                List.of(p1, p2, p3), List.of(expiredStrong, activeStrong, activeQuality), now);
        assertThat(result.strongPin()).isNotNull();
        assertThat(result.strongPin().getPostRecordId()).isEqualTo(2L);
        assertThat(result.regularPosts()).extracting(PostProjection::getId).containsExactly(1L, 3L);
        assertThat(result.regularPosts().get(0).isPinned()).isFalse();
        assertThat(result.regularPosts().get(1).isPinned()).isTrue();
        assertThat(result.regularPosts().get(1).getPinType()).isEqualTo(CommunityConstants.SCENE_PIN_TYPE_QUALITY);
    }

    @Test
    void anonymousValidationCardFormattingAndCanonicalJacksonBooleanKeys() throws Exception {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        PostProjection anonPost = basePost(9007199254740993L, now.minusSeconds(120).getEpochSecond());
        anonPost.setAnonymousEnabled(true);
        anonPost.setSelf(true);
        anonPost.setSourceSpaceId(555L);
        anonPost.setSourceSpaceName("秘密空间");
        anonPost.setAuthor(new PostAuthorVO("匿名同学", "https://cdn/anon.png", true));
        anonPost.setTags(List.of(
                new PostTagVO(1L, "t1", 1L),
                new PostTagVO(2L, "t2", 1L),
                new PostTagVO(3L, "t3", 1L),
                new PostTagVO(4L, "t4", 1L)
        ));
        anonPost.setLiked(true);
        anonPost.setFeatured(true);

        assertThat(assembler.isValidCurrentDiscoverPost(anonPost)).isTrue();
        FeedCardVO discoverCard = assembler.formatDiscoverCard(
                assembler.toFeedCard(anonPost, CommunityConstants.SCENE_DISCOVER, now));
        assertThat(discoverCard.getSourceSpaceId()).isEqualTo(0L);
        assertThat(discoverCard.getSourceSpaceName()).isEmpty();
        assertThat(discoverCard.getSourceAuthor()).isEqualTo("匿名同学");
        assertThat(discoverCard.getTags()).hasSize(3);

        // 校验 FeedCardVO 序列化结果：布尔键名严格唯一（仅 is_liked / is_pinned / is_featured / isSelf），绝无重复键
        String cardJson = objectMapper.writeValueAsString(discoverCard);
        JsonNode cardNode = objectMapper.readTree(cardJson);
        Set<String> cardKeys = collectFieldNames(cardNode);
        assertThat(cardKeys).contains("is_liked", "is_pinned", "is_featured", "isSelf");
        assertThat(cardKeys).doesNotContain("liked", "pinned", "featured", "self");
        assertThat(cardNode.get("id").asText()).isEqualTo("9007199254740993");

        // 校验 FeaturedFeedCardVO 序列化结果
        FeaturedFeedCardVO featuredCard = assembler.formatFeaturedCard(discoverCard, now, "http://127.0.0.1:3000");
        assertThat(featuredCard.getDetailUrl()).isEqualTo("http://127.0.0.1:3000/posts/9007199254740993?post_type=1");
        JsonNode featuredNode = objectMapper.readTree(objectMapper.writeValueAsString(featuredCard));
        Set<String> featuredKeys = collectFieldNames(featuredNode);
        assertThat(featuredKeys).contains("is_liked", "is_pinned", "is_featured", "detail_url");
        assertThat(featuredKeys).doesNotContain("liked", "pinned", "featured");

        // 匿名作者缺失或 isSelf 冲突必须拒绝
        anonPost.setAuthor(new PostAuthorVO("匿名同学", "https://cdn/anon.png", false));
        assertThat(assembler.isValidCurrentDiscoverPost(anonPost)).isFalse();

        // 点赞数格式化与入口计算
        assertThat(FeedCardAssembler.formatLikeCount(0)).isEqualTo("点赞");
        assertThat(FeedCardAssembler.formatLikeCount(12500)).isEqualTo("1w+");
        assertThat(FeedCardAssembler.formatLikeCount(100000)).isEqualTo("10w+");
        EntryVO entry = FeedCardAssembler.computeEntryState(
                new EntryNacosConfig(false, "广场", List.of(101L), 0L, 1_800_000_000L),
                1_700_000_000L, 0L, 101L);
        assertThat(entry.showEntry()).isTrue();
        assertThat(entry.showNewTag()).isTrue();
    }

    private static Set<String> collectFieldNames(JsonNode node) {
        Set<String> keys = new LinkedHashSet<>();
        Iterator<String> it = node.fieldNames();
        while (it.hasNext()) {
            keys.add(it.next());
        }
        return keys;
    }

    private static PostProjection basePost(long id, long publishTime) {
        PostProjection p = new PostProjection();
        p.setId(id);
        p.setPostId(id);
        p.setTitle("标题" + id);
        p.setStatus(CommunityConstants.POST_STATUS_ONLINE);
        p.setCoverType(CommunityConstants.COVER_TYPE_IMAGE);
        p.setPostType(CommunityConstants.POST_TYPE_IMAGE);
        p.setPublishTime(publishTime);
        p.setUpdatedAt(publishTime);
        p.setTargetAudience(List.of(CommunityConstants.TARGET_AUDIENCE_DISCOVER));
        return p;
    }
}
