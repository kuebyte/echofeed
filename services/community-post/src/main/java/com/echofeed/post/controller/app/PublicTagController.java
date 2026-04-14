package com.echofeed.post.controller.app;

import com.echofeed.post.common.FlexibleIdParser;
import com.echofeed.post.common.PostResponse;
import com.echofeed.post.dto.tag.TagTreeReqDTO;
import com.echofeed.post.service.TagService;
import com.echofeed.post.vo.common.ListVO;
import com.echofeed.post.vo.tag.TagNamesVO;
import com.echofeed.post.vo.tag.TagTreeNodeVO;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * C 端公开标签查询控制器（{@code /api/v1/posts/tags-tree}、{@code /api/v1/tags/tree}、{@code /api/v1/tags/names}）。
 */
@RestController
@RequiredArgsConstructor
public class PublicTagController {

    private final TagService tagService;

    @PostMapping("/api/v1/posts/tags-tree")
    public PostResponse<ListVO<TagTreeNodeVO>> publicPostTagsTree(
            @RequestBody(required = false) @Valid TagTreeReqDTO req
    ) {
        Integer audience = req != null ? req.getTargetAudience() : null;
        return PostResponse.ok(ListVO.of(tagService.getTagTree(audience)));
    }

    @GetMapping("/api/v1/tags/tree")
    public PostResponse<ListVO<TagTreeNodeVO>> publicGetTagsTree(
            @RequestParam(value = "target_audience", required = false) Integer targetAudience
    ) {
        return PostResponse.ok(ListVO.of(tagService.getTagTree(targetAudience)));
    }

    @GetMapping("/api/v1/tags/names")
    public PostResponse<TagNamesVO> publicGetTagNames(
            @RequestParam(value = "ids", required = false) String idsParam
    ) {
        if (idsParam == null || idsParam.isBlank()) {
            return PostResponse.ok(new TagNamesVO(Collections.emptyMap()));
        }
        List<Long> ids = FlexibleIdParser.parsePositiveList(
                Arrays.stream(idsParam.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList()
        );
        return PostResponse.ok(tagService.getTagNamesView(ids));
    }
}
