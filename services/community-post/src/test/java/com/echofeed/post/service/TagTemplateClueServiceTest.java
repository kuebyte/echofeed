package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.id.IdGenerator;
import com.echofeed.post.MyBatisPlusTestSupport;
import com.echofeed.post.common.TemplateAudienceDeserializer;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.dto.clue.SubmitClueReqDTO;
import com.echofeed.post.dto.templategroup.CreateTemplateGroupReqDTO;
import com.echofeed.post.dto.templategroup.TemplateItemReqDTO;
import com.echofeed.post.entity.ClueEntity;
import com.echofeed.post.entity.TagCategoryEntity;
import com.echofeed.post.entity.TagEntity;
import com.echofeed.post.entity.TemplateGroupEntity;
import com.echofeed.post.entity.TemplateItemEntity;
import com.echofeed.post.enums.ClueContactType;
import com.echofeed.post.enums.ClueStatus;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.TagStatus;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.enums.TemplateGroupStatus;
import com.echofeed.post.manager.AccountManager;
import com.echofeed.post.mapper.ClueMapper;
import com.echofeed.post.mapper.TagCategoryMapper;
import com.echofeed.post.mapper.TagMapper;
import com.echofeed.post.mapper.TemplateGroupMapper;
import com.echofeed.post.mapper.TemplateItemMapper;
import com.echofeed.post.vo.post.DictItemVO;
import com.echofeed.post.vo.tag.TagTreeNodeVO;
import com.echofeed.post.vo.templategroup.TemplateGroupVO;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 标签规则、模板组批量写入与强类型投放对象反序列化、投稿线索状态机（RPC 前置事务外）及字典枚举单元测试。
 */
@ExtendWith(MockitoExtension.class)
class TagTemplateClueServiceTest {

    @Mock
    private TagCategoryMapper tagCategoryMapper;
    @Mock
    private TagMapper tagMapper;
    @Mock
    private TemplateGroupMapper templateGroupMapper;
    @Mock
    private TemplateItemMapper templateItemMapper;
    @Mock
    private ClueMapper clueMapper;
    @Mock
    private IdGenerator idGenerator;
    @Mock
    private AccountManager accountManager;

    @BeforeAll
    static void initMyBatisLambdaCache() {
        MyBatisPlusTestSupport.initCoreEntityLambdaCache();
    }

    @Test
    void tagValidationEnforcesMaxThreeDistinctCategoriesAndEnabledStatus() {
        TagService tagService = new TagService(tagCategoryMapper, tagMapper);

        // 超过 3 个标签拒绝
        BusinessException tooMany = assertThrows(BusinessException.class,
                () -> tagService.validatePostTagIds(List.of(1L, 2L, 3L, 4L)));
        assertEquals(PostErrorCode.POST_TAGS_TOO_MANY.getCode(), tooMany.getCode());

        // 同分类重复选择两个标签拒绝
        TagEntity t1 = new TagEntity();
        t1.setId(1L);
        t1.setCategoryId(10L);
        t1.setStatus((short) TagStatus.ENABLED.getCode());
        t1.setIsDeleted(false);
        TagEntity t2 = new TagEntity();
        t2.setId(2L);
        t2.setCategoryId(10L);
        t2.setStatus((short) TagStatus.ENABLED.getCode());
        t2.setIsDeleted(false);
        when(tagMapper.selectByIds(List.of(1L, 2L))).thenReturn(List.of(t1, t2));

        BusinessException sameCat = assertThrows(BusinessException.class,
                () -> tagService.validatePostTagIds(List.of(1L, 2L)));
        assertEquals(PostErrorCode.POST_TAGS_SAME_CATEGORY.getCode(), sameCat.getCode());

        // 停用标签拒绝
        t2.setCategoryId(20L);
        t2.setStatus((short) TagStatus.DISABLED.getCode());
        BusinessException disabled = assertThrows(BusinessException.class,
                () -> tagService.validatePostTagIds(List.of(1L, 2L)));
        assertEquals(PostErrorCode.POST_TAG_DISABLED.getCode(), disabled.getCode());

        // 合法不同分类且启用态放行
        t2.setStatus((short) TagStatus.ENABLED.getCode());
        tagService.validatePostTagIds(List.of(1L, 2L));
    }

    @Test
    @SuppressWarnings("unchecked")
    void tagTreeFiltersByTargetAudienceIncludingGeneral() {
        TagService tagService = new TagService(tagCategoryMapper, tagMapper);
        TagCategoryEntity c1 = new TagCategoryEntity();
        c1.setId(1L);
        c1.setName("技术讨论");
        c1.setTargetAudience((short) 1);
        c1.setSortOrder((short) 1);
        TagCategoryEntity c2 = new TagCategoryEntity();
        c2.setId(2L);
        c2.setName("精选专栏");
        c2.setTargetAudience((short) 2);
        c2.setSortOrder((short) 2);
        TagEntity t1 = new TagEntity();
        t1.setId(11L);
        t1.setCategoryId(1L);
        t1.setName("架构");
        t1.setTargetAudience((short) 3);

        when(tagCategoryMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(c1, c2));
        when(tagMapper.selectList(any(LambdaQueryWrapper.class))).thenReturn(List.of(t1));

        List<TagTreeNodeVO> tree = tagService.getTagTree(1);
        assertEquals(1, tree.size());
        assertEquals("技术讨论", tree.getFirst().getName());
        assertEquals(1, tree.getFirst().getChildren().size());
    }

    @Test
    @SuppressWarnings("unchecked")
    void templateGroupCannotDeleteWhenEnabledAndBatchInsertsItemsViaXml() throws Exception {
        TemplateGroupService tgService = new TemplateGroupService(templateGroupMapper, templateItemMapper, idGenerator);

        TemplateGroupEntity enabledGroup = new TemplateGroupEntity();
        enabledGroup.setId(5001L);
        enabledGroup.setStatus((long) TemplateGroupStatus.ENABLED.getCode());
        enabledGroup.setIsDeleted(false);
        when(templateGroupMapper.selectById(5001L)).thenReturn(enabledGroup);

        BusinessException ex = assertThrows(BusinessException.class, () -> tgService.delete(5001L, 1L));
        assertEquals(PostErrorCode.TEMPLATE_GROUP_ENABLED.getCode(), ex.getCode());

        when(templateGroupMapper.selectCount(any(LambdaQueryWrapper.class))).thenReturn(0L);
        when(templateGroupMapper.countAliveByNameIgnoreCase("秋季海报", null)).thenReturn(0L);
        when(idGenerator.nextId(PostConstants.BIZ_TAG_TEMPLATE_GROUP)).thenReturn(8001L);
        when(idGenerator.nextId(PostConstants.BIZ_TAG_TEMPLATE_ITEM)).thenReturn(9001L, 9002L);

        TemplateItemReqDTO item1 = new TemplateItemReqDTO();
        item1.setImageUrl("https://cdn.example.com/tpl1.png");
        TemplateItemReqDTO item2 = new TemplateItemReqDTO();
        item2.setImageUrl("https://cdn.example.com/tpl2.png");
        CreateTemplateGroupReqDTO req = new CreateTemplateGroupReqDTO();
        req.setName("秋季海报");
        req.setTargetAudience(TargetAudience.DISCOVER.getCode());
        req.setItems(List.of(item1, item2));

        TemplateGroupVO created = tgService.create(req, 1L);
        assertEquals(8001L, created.getId());
        assertEquals(2, created.getItems().size());
        assertEquals(9001L, created.getItems().getFirst().getId());
        // 确认采用 XML 批量写入 batchInsert，消除循环单插
        verify(templateItemMapper).batchInsert(anyList());
        verify(templateItemMapper, never()).insert(any(TemplateItemEntity.class));

        // 校验强类型 targetAudience 反序列化器同时兼容数字、字符串编码与场景别名
        ObjectMapper om = new ObjectMapper();
        CreateTemplateGroupReqDTO parsedAlias = om.readValue(
                "{\"name\":\"海报\",\"target_audience\":\"featured\"}", CreateTemplateGroupReqDTO.class);
        assertEquals(2, parsedAlias.getTargetAudience());
        CreateTemplateGroupReqDTO parsedNum = om.readValue(
                "{\"name\":\"海报\",\"target_audience\":1}", CreateTemplateGroupReqDTO.class);
        assertEquals(1, parsedNum.getTargetAudience());
        assertEquals(1, TemplateAudienceDeserializer.parseString("discover"));
        assertEquals(2, TemplateAudienceDeserializer.parseString("2"));
        assertEquals(-1, TemplateAudienceDeserializer.parseString("invalid"));
        assertNull(TemplateAudienceDeserializer.parseString("   "));
    }

    @Test
    void clueSubmissionPreloadsSpaceNameBeforeDbInsertAndEnforcesIrreversibleStatusTransitions() {
        ClueService clueService = new ClueService(clueMapper, idGenerator, accountManager);
        when(idGenerator.nextId(PostConstants.BIZ_TAG_CLUE)).thenReturn(6001L);
        when(accountManager.getSpaceName(88L)).thenReturn("开源圈");

        SubmitClueReqDTO req = new SubmitClueReqDTO();
        req.setIntentTags(List.of(1L));
        req.setDescription("希望分享一次线上排障经历");
        req.setContactType(ClueContactType.WECHAT.getCode());
        req.setContactValue("wx_demo_01");
        req.setContentSource(ContentSource.CREATOR.getCode());
        req.setAuthorName("周舟");

        long clueId = clueService.submitClue(req, 2001L, 88L);
        assertEquals(6001L, clueId);

        // 校验外部空间名 RPC 前置在数据库写入之前
        InOrder order = inOrder(accountManager, clueMapper);
        order.verify(accountManager).getSpaceName(88L);
        order.verify(clueMapper).insert(any(ClueEntity.class));

        // 状态机校验：1(待处理) -> 3(已采纳) 跳过 2(已联系) 被拒绝
        ClueEntity pending = new ClueEntity();
        pending.setId(6001L);
        pending.setStatus((short) ClueStatus.PENDING.getCode());
        when(clueMapper.selectById(6001L)).thenReturn(pending);

        BusinessException invalidTrans = assertThrows(BusinessException.class,
                () -> clueService.updateStatus(6001L, ClueStatus.ADOPTED.getCode(), 1L, "admin", "跳过联系"));
        assertEquals(PostErrorCode.CLUE_STATUS_TRANSITION.getCode(), invalidTrans.getCode());

        // 1 -> 2 合法
        clueService.updateStatus(6001L, ClueStatus.CONTACTED.getCode(), 1L, "admin", "已联系作者");
        assertEquals((short) ClueStatus.CONTACTED.getCode(), pending.getStatus());

        // 2 -> 3 终态合法，再改回 2 被拒绝
        clueService.updateStatus(6001L, ClueStatus.ADOPTED.getCode(), 1L, "admin", "采纳");
        assertThrows(BusinessException.class,
                () -> clueService.updateStatus(6001L, ClueStatus.CONTACTED.getCode(), 1L, "admin", "回退"));
    }

    @Test
    void dictServiceReturnsRegisteredEnumsAndRejectsUnknownType() {
        DictService dictService = new DictService();
        Map<String, List<DictItemVO>> tree = dictService.batchGetDictTree(
                List.of("source_type_enum", "audience_type_enum"));
        assertEquals(3, tree.get("source_type_enum").size());
        assertEquals(4, tree.get("audience_type_enum").size());

        BusinessException ex = assertThrows(BusinessException.class,
                () -> dictService.batchGetDictTree(List.of("unknown_dict")));
        assertEquals(PostErrorCode.META_DICT_TYPE_INVALID.getCode(), ex.getCode());
    }
}
