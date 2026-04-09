package com.echofeed.post.service;

import io.github.kuebyte.base.core.exception.BusinessException;
import com.echofeed.post.enums.ContentSource;
import com.echofeed.post.enums.PostErrorCode;
import com.echofeed.post.enums.TargetAudience;
import com.echofeed.post.vo.post.DictItemVO;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端字典枚举树查询服务（对应 {@code POST /api/admin/v1/post/batch_dict_tree}）。
 */
@Service
public class DictService {

    private static final Map<String, List<DictItemVO>> REGISTRY = Map.of(
            "source_type_enum", List.of(
                    new DictItemVO(ContentSource.CREATOR.getCode(), "创作者", List.of()),
                    new DictItemVO(ContentSource.MEMBER.getCode(), "成员", List.of()),
                    new DictItemVO(ContentSource.OFFICIAL.getCode(), "官方运营", List.of())
            ),
            "audience_type_enum", List.of(
                    new DictItemVO(TargetAudience.DISCOVER.getCode(), "发现频道", List.of()),
                    new DictItemVO(TargetAudience.FEATURED.getCode(), "精选频道", List.of()),
                    new DictItemVO(TargetAudience.GENERAL.getCode(), "通用受众", List.of()),
                    new DictItemVO(TargetAudience.INSTITUTION.getCode(), "机构", List.of())
            )
    );

    public Map<String, List<DictItemVO>> batchGetDictTree(List<String> metaDictTypes) {
        if (metaDictTypes == null || metaDictTypes.isEmpty()) {
            throw new BusinessException(PostErrorCode.META_DICT_TYPES_REQUIRED);
        }
        Map<String, List<DictItemVO>> result = new LinkedHashMap<>(metaDictTypes.size());
        for (String rawType : metaDictTypes) {
            if (rawType == null || rawType.isBlank()) {
                throw new BusinessException(PostErrorCode.META_DICT_TYPES_REQUIRED);
            }
            String key = rawType.trim();
            List<DictItemVO> items = REGISTRY.get(key);
            if (items == null) {
                throw new BusinessException(PostErrorCode.META_DICT_TYPE_INVALID, "未注册的字典类型: " + key);
            }
            result.put(key, items);
        }
        return result;
    }
}
