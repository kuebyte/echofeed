package com.echofeed.gateway.service;

import com.echofeed.api.post.dto.tag.TagTreeNodeDTO;
import io.github.kuebyte.base.core.exception.BusinessException;
import io.github.kuebyte.base.security.context.UserContext;
import com.echofeed.gateway.enums.GatewayErrorCode;
import com.echofeed.gateway.manager.PostDownstreamManager;
import com.echofeed.gateway.vo.TagNameItemVO;
import com.echofeed.gateway.vo.TagNamesVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 社区顶层标签名称列表服务（仅提取顶层分类标签并按 name 去重，id 序列化为字符串）。
 */
@Service
@RequiredArgsConstructor
public class TagsService {

    private final PostDownstreamManager postManager;

    /**
     * 校验查询参数并返回目标投放频道的去重顶层标签名称列表。
     */
    public TagNamesVO getTagNames(String rawTargetAudience, UserContext viewer) {
        if (viewer == null) {
            throw new BusinessException(GatewayErrorCode.UNAUTHORIZED, "未授权", "unauthorized");
        }
        if (rawTargetAudience == null || rawTargetAudience.isBlank()) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：target_audience 必填", "invalid_params");
        }
        int targetAudience;
        try {
            targetAudience = Integer.parseInt(rawTargetAudience.trim());
            if (targetAudience <= 0) {
                throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                        "参数错误：target_audience 必须为正整数", "invalid_params");
            }
        } catch (NumberFormatException ex) {
            throw new BusinessException(GatewayErrorCode.INVALID_PARAMS,
                    "参数错误：target_audience 必须为正整数", "invalid_params", ex);
        }
        return new TagNamesVO(getTagNames(targetAudience));
    }

    public List<TagNameItemVO> getTagNames(int targetAudience) {
        List<TagTreeNodeDTO> tree = postManager.getTagsTree(targetAudience);
        if (tree == null || tree.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new HashSet<>();
        List<TagNameItemVO> out = new ArrayList<>(tree.size());
        for (TagTreeNodeDTO item : tree) {
            if (item != null && item.getName() != null && !item.getName().isEmpty() && seen.add(item.getName())) {
                out.add(new TagNameItemVO(item.getId() != null ? item.getId() : 0L, item.getName()));
            }
        }
        return out;
    }
}
