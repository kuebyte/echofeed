package com.echofeed.post.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.id.IdGenerator;
import com.echofeed.post.common.SqlLikeUtils;
import com.echofeed.post.constant.PostConstants;
import com.echofeed.post.constant.TemplateGroupConstants;
import com.echofeed.post.converter.TemplateGroupConverter;
import com.echofeed.post.dto.templategroup.CreateTemplateGroupReqDTO;
import com.echofeed.post.dto.templategroup.DeleteTemplateItemsReqDTO;
import com.echofeed.post.dto.templategroup.ListTemplateGroupReqDTO;
import com.echofeed.post.dto.templategroup.TemplateItemReqDTO;
import com.echofeed.post.dto.templategroup.UpdateTemplateGroupReqDTO;
import com.echofeed.post.dto.templategroup.UploadTemplateItemsReqDTO;
import com.echofeed.post.entity.TemplateGroupEntity;
import com.echofeed.post.entity.TemplateGroupUsageRow;
import com.echofeed.post.entity.TemplateItemEntity;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.enums.TemplateGroupStatus;
import com.echofeed.post.mapper.TemplateGroupMapper;
import com.echofeed.post.mapper.TemplateItemMapper;
import com.echofeed.post.vo.common.PageListVO;
import com.echofeed.post.vo.templategroup.TemplateGroupVO;
import com.echofeed.post.vo.templategroup.TemplateItemVO;
import com.echofeed.post.vo.templategroup.UploadTemplateItemsVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 发帖模板组服务（主键由 {@link IdGenerator} 生成，素材批量写入统一走 XML {@code batchInsert} 消除循环单插）。
 */
@Service
public class TemplateGroupService {

    private final TemplateGroupMapper groupMapper;
    private final TemplateItemMapper itemMapper;
    private final IdGenerator idGenerator;
    private final TemplateGroupConverter converter;

    @Autowired
    public TemplateGroupService(
            TemplateGroupMapper groupMapper,
            TemplateItemMapper itemMapper,
            IdGenerator idGenerator,
            TemplateGroupConverter converter
    ) {
        this.groupMapper = groupMapper;
        this.itemMapper = itemMapper;
        this.idGenerator = idGenerator;
        this.converter = converter;
    }

    /**
     * 供单元测试简化构造。
     */
    public TemplateGroupService(
            TemplateGroupMapper groupMapper,
            TemplateItemMapper itemMapper,
            IdGenerator idGenerator
    ) {
        this(groupMapper, itemMapper, idGenerator, TemplateGroupConverter.INSTANCE);
    }

    /**
     * C 端按投放对象查询全部启用态模板组及其模板素材列表。
     */
    public List<TemplateGroupVO> getAvailableByAudience(Integer targetAudience) {
        Long filterAudience = null;
        if (targetAudience != null && targetAudience != 0) {
            if (!TargetAudience.isValidTemplateGroupAudience(targetAudience)) {
                throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_INVALID_AUDIENCE);
            }
            filterAudience = targetAudience.longValue();
        }
        LambdaQueryWrapper<TemplateGroupEntity> wrapper = new LambdaQueryWrapper<TemplateGroupEntity>()
                .eq(TemplateGroupEntity::getIsDeleted, false)
                .eq(TemplateGroupEntity::getStatus, (long) TemplateGroupStatus.ENABLED.getCode())
                .orderByDesc(TemplateGroupEntity::getCreatedAt, TemplateGroupEntity::getId);
        if (filterAudience != null) {
            wrapper.eq(TemplateGroupEntity::getTargetAudience, filterAudience);
        }
        List<TemplateGroupEntity> groups = groupMapper.selectList(wrapper);
        return assembleGroupVOs(groups, false);
    }

    @Transactional(rollbackFor = Exception.class)
    public TemplateGroupVO create(CreateTemplateGroupReqDTO req, long operatorId) {
        String name = req != null && req.getName() != null ? req.getName().trim() : "";
        validateGroupName(name);
        Integer audience = req != null ? req.getTargetAudience() : null;
        if (audience == null || !TargetAudience.isValidTemplateGroupAudience(audience)) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_INVALID_AUDIENCE);
        }
        Long aliveCount = groupMapper.selectCount(
                new LambdaQueryWrapper<TemplateGroupEntity>().eq(TemplateGroupEntity::getIsDeleted, false));
        if (aliveCount != null && aliveCount >= TemplateGroupConstants.MAX_GROUP_COUNT) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_LIMIT_EXCEEDED);
        }
        if (groupMapper.countAliveByNameIgnoreCase(name, null) > 0L) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_NAME_DUPLICATE);
        }
        List<TemplateItemReqDTO> items = req.getItems();
        if (items != null) {
            for (TemplateItemReqDTO item : items) {
                validateItemUrl(item != null ? item.getImageUrl() : null);
            }
        }

        long now = Instant.now().getEpochSecond();
        long groupId = idGenerator.nextId(PostConstants.BIZ_TAG_TEMPLATE_GROUP);
        long op = operatorId > 0L ? operatorId : (req.getOperatorId() != null ? req.getOperatorId() : 0L);

        TemplateGroupEntity group = new TemplateGroupEntity();
        group.setId(groupId);
        group.setName(name);
        group.setTargetAudience(audience.longValue());
        group.setStatus((long) TemplateGroupStatus.ENABLED.getCode());
        group.setCreatedBy(op);
        group.setUpdatedBy(op);
        group.setCreatedAt(now);
        group.setUpdatedAt(now);
        group.setIsDeleted(false);
        groupMapper.insert(group);

        List<TemplateItemEntity> entities = new ArrayList<>();
        if (items != null && !items.isEmpty()) {
            long idx = 0L;
            for (TemplateItemReqDTO itemReq : items) {
                long itemId = idGenerator.nextId(PostConstants.BIZ_TAG_TEMPLATE_ITEM);
                long sortOrder = itemReq.getSortOrder() > 0L ? itemReq.getSortOrder() : ++idx;
                TemplateItemEntity item = new TemplateItemEntity();
                item.setId(itemId);
                item.setTemplateGroupId(groupId);
                item.setImageUrl(itemReq.getImageUrl().trim());
                item.setSortOrder(sortOrder);
                item.setCreatedAt(now);
                item.setIsDeleted(false);
                entities.add(item);
            }
            itemMapper.batchInsert(entities);
        }
        return converter.toGroupVO(group, 0L, converter.toItemVOList(entities));
    }

    public PageListVO<TemplateGroupVO> listAdmin(ListTemplateGroupReqDTO req) {
        int pageNum = (req != null && req.getPageNum() > 0) ? req.getPageNum() : 1;
        int pageSize = (req != null && req.getPageSize() > 0) ? Math.min(req.getPageSize(), 100) : 20;
        String escapedName = req != null ? SqlLikeUtils.escapeLike(req.getName()) : null;
        Long audience = null;
        if (req != null && req.getTargetAudience() != null && req.getTargetAudience() != 0) {
            if (!TargetAudience.isValidTemplateGroupAudience(req.getTargetAudience())) {
                throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_INVALID_AUDIENCE);
            }
            audience = req.getTargetAudience().longValue();
        }
        Long status = (req != null && req.getStatus() != null && req.getStatus() > 0L) ? req.getStatus() : null;
        if (status != null && !TemplateGroupStatus.isValid(status.intValue())) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_INVALID_STATUS);
        }
        Long start = req != null ? req.getCreatedAtStart() : null;
        Long end = req != null ? req.getCreatedAtEnd() : null;

        IPage<TemplateGroupEntity> pageResult = groupMapper.selectAdminPage(
                new Page<>(pageNum, pageSize), escapedName, audience, status, start, end);
        if (pageResult == null || pageResult.getTotal() == 0L) {
            return PageListVO.empty();
        }
        List<TemplateGroupEntity> records = pageResult.getRecords();
        if (records == null || records.isEmpty()) {
            return PageListVO.of(List.of(), pageResult.getTotal());
        }
        return PageListVO.of(assembleGroupVOs(records, true), pageResult.getTotal());
    }

    public TemplateGroupVO getDetail(long id) {
        TemplateGroupEntity group = requireAliveGroup(id);
        return assembleGroupVOs(List.of(group), true).getFirst();
    }

    @Transactional(rollbackFor = Exception.class)
    public TemplateGroupVO update(UpdateTemplateGroupReqDTO req, long operatorId) {
        if (req == null || req.getId() == null || req.getId() <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "模板组 ID 非法");
        }
        TemplateGroupEntity group = requireAliveGroup(req.getId());
        if (req.getName() != null) {
            String name = req.getName().trim();
            validateGroupName(name);
            if (groupMapper.countAliveByNameIgnoreCase(name, group.getId()) > 0L) {
                throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_NAME_DUPLICATE);
            }
            group.setName(name);
        }
        if (req.getTargetAudience() != null) {
            if (!TargetAudience.isValidTemplateGroupAudience(req.getTargetAudience())) {
                throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_INVALID_AUDIENCE);
            }
            group.setTargetAudience(req.getTargetAudience().longValue());
        }
        if (req.getRemoveItemIds() != null && !req.getRemoveItemIds().isEmpty()) {
            softDeleteItemsByGroupAndIds(group.getId(), req.getRemoveItemIds());
        }
        long op = operatorId > 0L ? operatorId : (req.getOperatorId() != null ? req.getOperatorId() : 0L);
        group.setUpdatedBy(op);
        group.setUpdatedAt(Instant.now().getEpochSecond());
        groupMapper.updateById(group);
        return getDetail(group.getId());
    }

    @Transactional(rollbackFor = Exception.class)
    public UploadTemplateItemsVO uploadItems(UploadTemplateItemsReqDTO req, long operatorId) {
        if (req == null || req.getTemplateGroupId() == null || req.getTemplateGroupId() <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "template_group_id 必须为正整数");
        }
        TemplateGroupEntity group = requireAliveGroup(req.getTemplateGroupId());
        List<TemplateItemReqDTO> toAdd = new ArrayList<>();
        if (req.getItems() != null) {
            toAdd.addAll(req.getItems());
        }
        if (req.getImageUrls() != null) {
            for (String url : req.getImageUrls()) {
                TemplateItemReqDTO item = new TemplateItemReqDTO();
                item.setImageUrl(url);
                toAdd.add(item);
            }
        }
        if (toAdd.isEmpty()) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_ITEMS_EMPTY);
        }
        for (TemplateItemReqDTO item : toAdd) {
            validateItemUrl(item != null ? item.getImageUrl() : null);
        }

        long maxSort = itemMapper.findMaxSortOrder(group.getId());
        long now = Instant.now().getEpochSecond();
        List<TemplateItemEntity> entities = new ArrayList<>(toAdd.size());
        List<Long> newIds = new ArrayList<>(toAdd.size());
        for (TemplateItemReqDTO itemReq : toAdd) {
            long itemId = idGenerator.nextId(PostConstants.BIZ_TAG_TEMPLATE_ITEM);
            long sort = itemReq.getSortOrder() > 0L ? itemReq.getSortOrder() : ++maxSort;
            TemplateItemEntity entity = new TemplateItemEntity();
            entity.setId(itemId);
            entity.setTemplateGroupId(group.getId());
            entity.setImageUrl(itemReq.getImageUrl().trim());
            entity.setSortOrder(sort);
            entity.setCreatedAt(now);
            entity.setIsDeleted(false);
            entities.add(entity);
            newIds.add(itemId);
        }
        itemMapper.batchInsert(entities);

        long op = operatorId > 0L ? operatorId : (req.getOperatorId() != null ? req.getOperatorId() : 0L);
        group.setUpdatedBy(op);
        group.setUpdatedAt(now);
        groupMapper.updateById(group);
        return new UploadTemplateItemsVO(newIds, converter.toItemVOList(entities));
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteItems(DeleteTemplateItemsReqDTO req, long operatorId) {
        if (req == null || req.getTemplateGroupId() == null || req.getTemplateGroupId() <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "template_group_id 必须为正整数");
        }
        if (req.getItemIds() == null || req.getItemIds().isEmpty()) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_ITEMS_EMPTY);
        }
        TemplateGroupEntity group = requireAliveGroup(req.getTemplateGroupId());
        softDeleteItemsByGroupAndIds(group.getId(), req.getItemIds());
        long op = operatorId > 0L ? operatorId : (req.getOperatorId() != null ? req.getOperatorId() : 0L);
        group.setUpdatedBy(op);
        group.setUpdatedAt(Instant.now().getEpochSecond());
        groupMapper.updateById(group);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateStatus(long id, int status, long operatorId) {
        if (!TemplateGroupStatus.isValid(status)) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_INVALID_STATUS);
        }
        TemplateGroupEntity group = requireAliveGroup(id);
        group.setStatus((long) status);
        group.setUpdatedBy(operatorId);
        group.setUpdatedAt(Instant.now().getEpochSecond());
        groupMapper.updateById(group);
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(long id, long operatorId) {
        TemplateGroupEntity group = requireAliveGroup(id);
        if (group.getStatus() != null && group.getStatus() == TemplateGroupStatus.ENABLED.getCode()) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_ENABLED);
        }
        group.setIsDeleted(true);
        group.setUpdatedBy(operatorId);
        group.setUpdatedAt(Instant.now().getEpochSecond());
        groupMapper.updateById(group);
        itemMapper.update(null, new LambdaUpdateWrapper<TemplateItemEntity>()
                .eq(TemplateItemEntity::getIsDeleted, false)
                .eq(TemplateItemEntity::getTemplateGroupId, id)
                .set(TemplateItemEntity::getIsDeleted, true));
    }

    public boolean isNameDuplicate(String name, Long excludeId) {
        String trimmed = name != null ? name.trim() : "";
        validateGroupName(trimmed);
        return groupMapper.countAliveByNameIgnoreCase(trimmed, excludeId) > 0L;
    }

    private void softDeleteItemsByGroupAndIds(long groupId, List<Long> itemIds) {
        List<Long> validIds = itemIds.stream().filter(id -> id != null && id > 0L).distinct().toList();
        if (validIds.isEmpty()) {
            return;
        }
        itemMapper.update(null, new LambdaUpdateWrapper<TemplateItemEntity>()
                .eq(TemplateItemEntity::getIsDeleted, false)
                .eq(TemplateItemEntity::getTemplateGroupId, groupId)
                .in(TemplateItemEntity::getId, validIds)
                .set(TemplateItemEntity::getIsDeleted, true));
    }

    private TemplateGroupEntity requireAliveGroup(long id) {
        if (id <= 0L) {
            throw new BusinessException(PostErrorCode.PARAM_INVALID, "模板组 ID 非法");
        }
        TemplateGroupEntity group = groupMapper.selectById(id);
        if (group == null || Boolean.TRUE.equals(group.getIsDeleted())) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_NOT_FOUND);
        }
        return group;
    }

    private List<TemplateGroupVO> assembleGroupVOs(List<TemplateGroupEntity> groups, boolean includeUsage) {
        if (groups == null || groups.isEmpty()) {
            return List.of();
        }
        List<Long> ids = groups.stream().map(TemplateGroupEntity::getId).toList();
        Map<Long, List<TemplateItemVO>> itemsMap = new HashMap<>();
        List<TemplateItemEntity> allItems = itemMapper.selectList(
                new LambdaQueryWrapper<TemplateItemEntity>()
                        .eq(TemplateItemEntity::getIsDeleted, false)
                        .in(TemplateItemEntity::getTemplateGroupId, ids)
                        .orderByAsc(TemplateItemEntity::getTemplateGroupId, TemplateItemEntity::getSortOrder, TemplateItemEntity::getId)
        );
        if (allItems != null) {
            for (TemplateItemEntity item : allItems) {
                itemsMap.computeIfAbsent(item.getTemplateGroupId(), k -> new ArrayList<>())
                        .add(converter.toItemVO(item));
            }
        }
        Map<Long, Long> usageMap = new HashMap<>();
        if (includeUsage) {
            List<TemplateGroupUsageRow> usageRows = groupMapper.batchCountUsage(ids);
            if (usageRows != null) {
                for (TemplateGroupUsageRow row : usageRows) {
                    if (row != null && row.groupId() != null) {
                        usageMap.put(row.groupId(), row.usageCount() != null ? row.usageCount() : 0L);
                    }
                }
            }
        }
        List<TemplateGroupVO> result = new ArrayList<>(groups.size());
        for (TemplateGroupEntity g : groups) {
            result.add(converter.toGroupVO(g, usageMap.getOrDefault(g.getId(), 0L), itemsMap.getOrDefault(g.getId(), List.of())));
        }
        return result;
    }

    private static void validateGroupName(String name) {
        if (name == null || name.isEmpty()) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_NAME_EMPTY);
        }
        if (PostConstants.codePointCount(name) > TemplateGroupConstants.NAME_MAX_LEN) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_NAME_TOO_LONG);
        }
    }

    private static void validateItemUrl(String url) {
        if (url == null || url.isBlank()) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_ITEM_URL_EMPTY);
        }
        if (url.trim().length() > TemplateGroupConstants.ITEM_URL_MAX_LEN) {
            throw new BusinessException(PostErrorCode.TEMPLATE_GROUP_ITEM_URL_TOO_LONG);
        }
    }
}
