package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.common.SqlLikeUtils;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.constant.TagConstants;
import com.echofeed.post.converter.TagConverter;
import com.echofeed.post.dto.tag.CreateTagCategoryReqDTO;
import com.echofeed.post.dto.tag.CreateTagReqDTO;
import com.echofeed.post.dto.tag.ListTagsReqDTO;
import com.echofeed.post.dto.tag.UpdateTagCategoryReqDTO;
import com.echofeed.post.dto.tag.UpdateTagReqDTO;
import com.echofeed.post.entity.PostTagRow;
import com.echofeed.post.entity.TagCategoryEntity;
import com.echofeed.post.entity.TagEntity;
import com.echofeed.post.entity.TagUseCountRow;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.TagAction;
import com.echofeed.post.enums.TagStatus;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.mapper.TagCategoryMapper;
import com.echofeed.post.mapper.TagMapper;
import com.echofeed.post.vo.tag.TagCategoryVO;
import com.echofeed.post.vo.tag.TagChildVO;
import com.echofeed.post.vo.tag.TagTreeNodeVO;
import com.echofeed.post.vo.tag.TagVO;
import com.echofeed.post.vo.tag.TagWithCountVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 社区标签分类与标签服务（单表 CRUD 统一走 MyBatis-Plus {@link LambdaQueryWrapper}，关联统计与检索走 XML Mapper）。
 */
@Service
public class TagService {

    private final TagCategoryMapper categoryMapper;
    private final TagMapper tagMapper;
    private final TagConverter tagConverter;

    @Autowired
    public TagService(TagCategoryMapper categoryMapper, TagMapper tagMapper, TagConverter tagConverter) {
        this.categoryMapper = categoryMapper;
        this.tagMapper = tagMapper;
        this.tagConverter = tagConverter;
    }

    /**
     * 供单元测试简化构造（默认使用 MapStruct 单例转换器）。
     */
    public TagService(TagCategoryMapper categoryMapper, TagMapper tagMapper) {
        this(categoryMapper, tagMapper, TagConverter.INSTANCE);
    }

    @Transactional(rollbackFor = Exception.class)
    public TagCategoryVO createCategory(CreateTagCategoryReqDTO req) {
        String name = req != null && req.getName() != null ? req.getName().trim() : "";
        if (name.isEmpty() || PostConstants.codePointCount(name) > TagConstants.CATEGORY_NAME_MAX_LEN) {
            throw new BusinessException(PostErrorCode.TAG_CATEGORY_NAME_TOO_LONG);
        }
        int audience = (req == null || req.getTargetAudience() == 0)
                ? TargetAudience.GENERAL.getCode()
                : req.getTargetAudience();
        if (!TargetAudience.isValidTagAudience(audience)) {
            throw new BusinessException(PostErrorCode.TAG_CATEGORY_TARGET_AUDIENCE);
        }
        if (findAliveCategoryByName(name) != null) {
            throw new BusinessException(PostErrorCode.TAG_CATEGORY_NAME_EXISTS);
        }
        long now = Instant.now().getEpochSecond();
        TagCategoryEntity entity = new TagCategoryEntity();
        entity.setName(name);
        entity.setContentSource((short) 0);
        entity.setTargetAudience((short) audience);
        entity.setSortOrder((short) (req != null ? req.getSortOrder() : 0));
        entity.setIsDeleted(false);
        entity.setCreatedAt(now);
        categoryMapper.insert(entity);
        return tagConverter.toCategoryVO(entity);
    }

    @Transactional(rollbackFor = Exception.class)
    public TagCategoryVO updateCategory(UpdateTagCategoryReqDTO req) {
        if (req == null || req.getId() == null || req.getId() <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "分类 ID 非法");
        }
        TagCategoryEntity existing = categoryMapper.selectById(req.getId());
        if (existing == null || Boolean.TRUE.equals(existing.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.TAG_CATEGORY_NOT_FOUND);
        }
        if (req.getName() != null) {
            String trimmed = req.getName().trim();
            if (trimmed.isEmpty() || PostConstants.codePointCount(trimmed) > TagConstants.CATEGORY_NAME_MAX_LEN) {
                throw new BusinessException(PostErrorCode.TAG_CATEGORY_NAME_TOO_LONG);
            }
            if (!trimmed.equals(existing.getName())) {
                TagCategoryEntity dup = findAliveCategoryByName(trimmed);
                if (dup != null && !Objects.equals(dup.getId(), existing.getId())) {
                    throw new BusinessException(PostErrorCode.TAG_CATEGORY_NAME_EXISTS);
                }
            }
            existing.setName(trimmed);
        }
        if (req.getTargetAudience() != null) {
            if (!TargetAudience.isValidTagAudience(req.getTargetAudience())) {
                throw new BusinessException(PostErrorCode.TAG_CATEGORY_TARGET_AUDIENCE);
            }
            existing.setTargetAudience(req.getTargetAudience().shortValue());
        }
        if (req.getSortOrder() != null) {
            existing.setSortOrder(req.getSortOrder().shortValue());
        }
        categoryMapper.updateById(existing);
        return tagConverter.toCategoryVO(existing);
    }

    @Transactional(rollbackFor = Exception.class)
    public TagWithCountVO createTag(CreateTagReqDTO req) {
        if (req == null || req.getCategoryId() == null || req.getCategoryId() <= 0L) {
            throw new BusinessException(PostErrorCode.TAG_CATEGORY_NOT_FOUND);
        }
        TagCategoryEntity cat = categoryMapper.selectById(req.getCategoryId());
        if (cat == null || Boolean.TRUE.equals(cat.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.TAG_CATEGORY_NOT_FOUND);
        }
        String name = req.getName() != null ? req.getName().trim() : "";
        if (name.isEmpty()) {
            throw new BusinessException(PostErrorCode.TAG_NAME_REQUIRED);
        }
        if (PostConstants.codePointCount(name) > TagConstants.TAG_NAME_MAX_LEN) {
            throw new BusinessException(PostErrorCode.TAG_NAME_TOO_LONG);
        }
        int audience = req.getTargetAudience() == 0
                ? (cat.getTargetAudience() != null ? cat.getTargetAudience() : TargetAudience.GENERAL.getCode())
                : req.getTargetAudience();
        if (!TargetAudience.isValidTagAudience(audience)) {
            throw new BusinessException(PostErrorCode.TAG_TARGET_AUDIENCE);
        }
        if (findAliveTagByCategoryAndName(req.getCategoryId(), name) != null) {
            throw new BusinessException(PostErrorCode.TAG_NAME_EXISTS);
        }
        long now = Instant.now().getEpochSecond();
        TagEntity entity = new TagEntity();
        entity.setCategoryId(req.getCategoryId());
        entity.setName(name);
        entity.setStatus((short) TagStatus.ENABLED.getCode());
        entity.setIsDeleted(false);
        entity.setContentSource((short) 0);
        entity.setTargetAudience((short) audience);
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        tagMapper.insert(entity);
        return tagConverter.toTagWithCountVO(entity, 0L);
    }

    @Transactional(rollbackFor = Exception.class)
    public TagWithCountVO updateTag(UpdateTagReqDTO req) {
        if (req == null || req.getId() == null || req.getId() <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "标签 ID 非法");
        }
        TagEntity existing = tagMapper.selectById(req.getId());
        if (existing == null || Boolean.TRUE.equals(existing.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.TAG_NOT_FOUND);
        }
        long useCount = tagMapper.countActiveUsageByTagId(existing.getId());
        if (useCount > 0L) {
            throw new BusinessException(PostErrorCode.TAG_IN_USE_CANNOT_EDIT);
        }
        long targetCatId = req.getCategoryId() != null ? req.getCategoryId() : existing.getCategoryId();
        if (req.getCategoryId() != null && !Objects.equals(req.getCategoryId(), existing.getCategoryId())) {
            TagCategoryEntity cat = categoryMapper.selectById(req.getCategoryId());
            if (cat == null || Boolean.TRUE.equals(cat.getIsDeleted())) {
                throw new BusinessException(PostErrorCode.TAG_CATEGORY_NOT_FOUND);
            }
            existing.setCategoryId(req.getCategoryId());
        }
        String targetName = existing.getName();
        if (req.getName() != null) {
            String trimmed = req.getName().trim();
            if (trimmed.isEmpty()) {
                throw new BusinessException(PostErrorCode.TAG_NAME_REQUIRED);
            }
            if (PostConstants.codePointCount(trimmed) > TagConstants.TAG_NAME_MAX_LEN) {
                throw new BusinessException(PostErrorCode.TAG_NAME_TOO_LONG);
            }
            targetName = trimmed;
            existing.setName(trimmed);
        }
        TagEntity dup = findAliveTagByCategoryAndName(targetCatId, targetName);
        if (dup != null && !Objects.equals(dup.getId(), existing.getId())) {
            throw new BusinessException(PostErrorCode.TAG_NAME_EXISTS);
        }
        if (req.getTargetAudience() != null) {
            if (!TargetAudience.isValidTagAudience(req.getTargetAudience())) {
                throw new BusinessException(PostErrorCode.TAG_TARGET_AUDIENCE);
            }
            existing.setTargetAudience(req.getTargetAudience().shortValue());
        }
        existing.setUpdatedAt(Instant.now().getEpochSecond());
        tagMapper.updateById(existing);
        return tagConverter.toTagWithCountVO(existing, useCount);
    }

    public List<TagWithCountVO> listTags(ListTagsReqDTO req) {
        Long catId = req != null ? req.getCategoryId() : null;
        String escapedName = req != null ? SqlLikeUtils.escapeLike(req.getName()) : null;
        Integer status = req != null ? req.getStatus() : null;
        Integer audience = req != null ? req.getTargetAudience() : null;
        if (audience != null && !TargetAudience.isValidTagAudience(audience)) {
            throw new BusinessException(PostErrorCode.TAG_TARGET_AUDIENCE);
        }
        List<TagEntity> rows = tagMapper.listAlive(catId, escapedName, status, audience);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<Long> ids = rows.stream().map(TagEntity::getId).toList();
        Map<Long, Long> useMap = new HashMap<>();
        List<TagUseCountRow> usageRows = tagMapper.batchCountActiveUsage(ids);
        if (usageRows != null) {
            for (TagUseCountRow row : usageRows) {
                if (row != null && row.tagId() != null) {
                    useMap.put(row.tagId(), row.useCount() != null ? row.useCount() : 0L);
                }
            }
        }
        List<TagWithCountVO> out = new ArrayList<>(rows.size());
        for (TagEntity entity : rows) {
            out.add(tagConverter.toTagWithCountVO(entity, useMap.getOrDefault(entity.getId(), 0L)));
        }
        return out;
    }

    @Transactional(rollbackFor = Exception.class)
    public void changeTagStatus(long id, String action) {
        if (id <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "标签 ID 非法");
        }
        TagAction parsedAction = TagAction.fromCode(action);
        if (parsedAction == null) {
            throw new BusinessException(PostErrorCode.TAG_ACTION_INVALID);
        }
        TagEntity existing = tagMapper.selectById(id);
        if (existing == null || Boolean.TRUE.equals(existing.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.TAG_NOT_FOUND);
        }
        long now = Instant.now().getEpochSecond();
        switch (parsedAction) {
            case ENABLE -> {
                existing.setStatus((short) TagStatus.ENABLED.getCode());
                existing.setUpdatedAt(now);
                tagMapper.updateById(existing);
            }
            case DISABLE -> {
                existing.setStatus((short) TagStatus.DISABLED.getCode());
                existing.setUpdatedAt(now);
                tagMapper.updateById(existing);
            }
            case DELETE -> {
                if (tagMapper.countActiveUsageByTagId(id) > 0L) {
                    throw new BusinessException(PostErrorCode.TAG_CANNOT_DELETE);
                }
                existing.setIsDeleted(true);
                existing.setUpdatedAt(now);
                tagMapper.updateById(existing);
            }
        }
    }

    /**
     * 获取启用态标签树（按分类 sort_order, id 排序；传入 targetAudience 时保留精确匹配及通用=3）。
     */
    public List<TagTreeNodeVO> getTagTree(Integer targetAudience) {
        if (targetAudience != null && !TargetAudience.isValidTagAudience(targetAudience)) {
            throw new BusinessException(PostErrorCode.TAG_TARGET_AUDIENCE);
        }
        List<TagCategoryEntity> categories = categoryMapper.selectList(
                new LambdaQueryWrapper<TagCategoryEntity>()
                        .eq(TagCategoryEntity::getIsDeleted, false)
                        .orderByAsc(TagCategoryEntity::getSortOrder, TagCategoryEntity::getId)
        );
        List<TagEntity> tags = tagMapper.selectList(
                new LambdaQueryWrapper<TagEntity>()
                        .eq(TagEntity::getIsDeleted, false)
                        .eq(TagEntity::getStatus, (short) TagStatus.ENABLED.getCode())
                        .orderByAsc(TagEntity::getCategoryId, TagEntity::getId)
        );

        Map<Long, List<TagChildVO>> childrenByCat = new HashMap<>();
        if (tags != null) {
            for (TagEntity tag : tags) {
                int ta = tag.getTargetAudience() != null ? tag.getTargetAudience() : TargetAudience.GENERAL.getCode();
                if (targetAudience != null && ta != targetAudience && ta != TargetAudience.GENERAL.getCode()) {
                    continue;
                }
                childrenByCat.computeIfAbsent(tag.getCategoryId(), k -> new ArrayList<>())
                        .add(tagConverter.toTagChildVO(tag));
            }
        }

        List<TagTreeNodeVO> result = new ArrayList<>();
        if (categories != null) {
            for (TagCategoryEntity cat : categories) {
                int catTa = cat.getTargetAudience() != null ? cat.getTargetAudience() : TargetAudience.GENERAL.getCode();
                if (targetAudience != null && catTa != targetAudience && catTa != TargetAudience.GENERAL.getCode()) {
                    continue;
                }
                TagTreeNodeVO node = new TagTreeNodeVO();
                node.setId(cat.getId());
                node.setName(cat.getName());
                node.setTargetAudience(catTa);
                node.setSortOrder(cat.getSortOrder() != null ? cat.getSortOrder() : 0);
                node.setChildren(childrenByCat.getOrDefault(cat.getId(), List.of()));
                result.add(node);
            }
        }
        return result;
    }

    /**
     * 按 ID 批量查询标签名称映射（供公开标签名查询接口与 Feed 重建使用）。
     */
    public Map<Long, String> getTagNamesByIds(Collection<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<TagEntity> list = tagMapper.selectByIds(tagIds);
        if (list == null || list.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, String> map = new LinkedHashMap<>(list.size());
        for (TagEntity t : list) {
            if (t != null && t.getId() != null) {
                map.put(t.getId(), t.getName());
            }
        }
        return map;
    }

    /**
     * 按 ID 列表批量查询标签名称视图对象（键已转为十进制字符串，供公开 HTTP 接口直接返回）。
     */
    public com.echofeed.post.vo.tag.TagNamesVO getTagNamesView(Collection<Long> tagIds) {
        Map<Long, String> raw = getTagNamesByIds(tagIds);
        if (raw.isEmpty()) {
            return new com.echofeed.post.vo.tag.TagNamesVO(Collections.emptyMap());
        }
        Map<String, String> strKeyMap = new LinkedHashMap<>(raw.size());
        raw.forEach((k, v) -> strKeyMap.put(String.valueOf(k), v));
        return new com.echofeed.post.vo.tag.TagNamesVO(strKeyMap);
    }

    /**
     * 校验帖子选择的标签列表（数量 ≤3、全部存在且处于启用未删除态、同一分类最多选 1 个）。
     */
    public void validatePostTagIds(List<Long> tagIds) {
        if (tagIds == null || tagIds.isEmpty()) {
            return;
        }
        List<Long> distinct = tagIds.stream().filter(id -> id != null && id > 0L).distinct().toList();
        if (distinct.isEmpty()) {
            return;
        }
        if (distinct.size() > PostConstants.TAG_MAX_COUNT) {
            throw new BusinessException(PostErrorCode.POST_TAGS_TOO_MANY);
        }
        List<TagEntity> tags = tagMapper.selectByIds(distinct);
        if (tags == null || tags.size() != distinct.size()) {
            throw new BusinessException(PostErrorCode.POST_TAG_DISABLED);
        }
        Set<Long> seenCategories = new HashSet<>(tags.size());
        for (TagEntity tag : tags) {
            if (Boolean.TRUE.equals(tag.getIsDeleted())
                    || tag.getStatus() == null
                    || tag.getStatus() != TagStatus.ENABLED.getCode()) {
                throw new BusinessException(PostErrorCode.POST_TAG_DISABLED);
            }
            if (!seenCategories.add(tag.getCategoryId())) {
                throw new BusinessException(PostErrorCode.POST_TAGS_SAME_CATEGORY);
            }
        }
    }

    /**
     * 批量加载帖子已绑定的标签视图映射（postId -> List<TagVO>）。
     */
    public Map<Long, List<TagVO>> batchGetTagsByPostIds(Collection<Long> postIds) {
        if (postIds == null || postIds.isEmpty()) {
            return Collections.emptyMap();
        }
        List<PostTagRow> rows = tagMapper.batchFindByPostIds(postIds);
        if (rows == null || rows.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<Long, List<TagVO>> result = new HashMap<>();
        for (PostTagRow row : rows) {
            result.computeIfAbsent(row.postId(), k -> new ArrayList<>())
                    .add(tagConverter.toTagVO(row));
        }
        return result;
    }

    private TagCategoryEntity findAliveCategoryByName(String name) {
        return categoryMapper.selectOne(
                new LambdaQueryWrapper<TagCategoryEntity>()
                        .eq(TagCategoryEntity::getIsDeleted, false)
                        .eq(TagCategoryEntity::getName, name)
                        .last("LIMIT 1")
        );
    }

    private TagEntity findAliveTagByCategoryAndName(long categoryId, String name) {
        return tagMapper.selectOne(
                new LambdaQueryWrapper<TagEntity>()
                        .eq(TagEntity::getIsDeleted, false)
                        .eq(TagEntity::getCategoryId, categoryId)
                        .eq(TagEntity::getName, name)
                        .last("LIMIT 1")
        );
    }
}
